# Rootless tethering with Shizuku

A laptop is connected to the phone's hotspot. What should happen when the user taps Stop?

| Action | Phone | Laptop |
| --- | --- | --- |
| Stop the VPN on the main screen | Can use its ordinary internet connection | Stays connected to the hotspot, but the protected route stops forwarding |
| Restart the VPN or switch profiles | Uses the new launch | Resumes on the new configuration; a network rebuild can interrupt the connection |
| Turn off the active switch on **Tethering** | Keeps its VPN | Android stops sharing before v2rayNG releases the route |

The first row is the **fail-closed** requirement. Keeping a route that goes nowhere is intentional: removing it while clients are connected could let Android send their traffic directly to mobile data or Wi-Fi. [Where protection ends](#where-protection-ends) explains why this is not a firewall guarantee.

- **Trying it out?** Start with [setup and status](#setup-and-status).
- **Reviewing the implementation?** Follow [one packet](#the-packet-path), then [the owners](#who-keeps-it-alive), [startup and shutdown](#review-the-control-flow) and [recovery](#failure-and-recovery).
- **Checking a change?** See [routing and DNS](#what-traffic-goes-through-xray), [compatibility](#compatibility) and [two regression checks](#two-regression-checks).

## Setup and status

1. On an Android 13 or newer phone, [start Shizuku][setup] (server v11 or newer). In v2rayNG, open **Tethering** below **Backup & Restore**.
2. Tap **Request permission**. Normally this opens Shizuku's permission dialog directly; you need not find v2rayNG in its app list first. If Shizuku suppresses the dialog after a permanent denial, the [permission handler][viewmodel] opens the manager instead. The page updates automatically.
3. Start v2rayNG in **VPN mode**. HEV requires a working local SOCKS listener. Native Xray TUN does not.
4. Choose **one** switch. To change modes, turn the active switch off first.

| Switch | What v2rayNG does | What you do |
| --- | --- | --- |
| USB tethering | Prepares the route. It does not enable USB sharing in Android. | Connect a cable and enable USB tethering in Android settings. |
| Wi-Fi hotspot | Prepares the route and starts Android's saved hotspot. | Connect a client using the phone's existing hotspot settings. |

The switches select how to start sharing, not which clients to protect. Android chooses a common upstream. Already active sharing types may disconnect and restart when protection begins. Turning the switch off stops active sharing types, including ones started outside v2rayNG.

### Reading the screen

- **Active · HEV TUN** or **Active · Native Xray TUN** means the engine is running. In USB mode this can happen before a cable is connected.
- **Routed through v2rayNG** requires an active sharing interface, a running engine and a matching upstream. The interface name shown is the one Android reported, not the one requested.
- **Internet blocked until v2rayNG restarts** means Android still points to the retained TUN but the engine is paused. Restart the VPN to resume, or turn off sharing.
- **Protection unconfirmed** is not a success state. If the [screen][screen] warns that clients may bypass v2rayNG, **turn off tethering in Android settings now**. This differs from the cancellation message, which asks you to wait briefly and try again.

## The packet path

Android normally forwards traffic from a **downstream** (USB, Wi-Fi hotspot, etc.) to an **upstream** (often mobile data or Wi-Fi). This forwarded traffic is not simply another app using the phone's [VPN][vpn-api]. Starting a VPN on the phone is not enough.

[Shizuku][shizuku-api] lets a user authorize a small service to run separately with Android shell privileges. The normal app does not become root. The service asks Android to create a [test network][test-network-api]. Despite its name, this is a real network with a kernel TUN interface. Android chooses the name, such as `testtun12`. A TUN supplies IP packets to a program through a file descriptor.

```text
client → Android tethering → testtunN → HEV → local SOCKS → main Xray
                                       or
                                     → second Xray → configured outbounds
```

Android still owns Wi-Fi, USB, DHCP, NAT, forwarding and client-side DNS service. The shell asks Android to **prefer** test networks. That is a global preference, not a firewall or a binding to this particular TUN. The service must independently check what Android chose. Another VPN, a developer test network, OEM restrictions or carrier policy can interfere.

For example, the phone VPN might use `tun0` and the laptop's packets might enter `testtun12`. Stopping the VPN can remove `tun0` while `testtun12` stays up. The numbers are examples, not identifiers the code assumes.

## Who keeps it alive

| Process | Owns | Why it matters |
| --- | --- | --- |
| UI | [ViewModel][viewmodel], shared [binding][connection], [sync receiver][sync-receiver], saved [intent][intent] | Closing the screen does not end a session. The UI can be recreated. |
| App `:daemon` | Main VPN, [launch snapshot][snapshot], [core lease][core-sync] and duplicate [network hold][hold] | Can retain the TUN when Shizuku disappears. A living daemon need not have a running VPN. |
| Shell UserService | [Tethering control][service], test network, secondary engine and upstream monitor | Can retire the engine while holding the network if the daemon dies. |

A **hold** keeps a TUN descriptor open and a network request registered. The descriptor keeps the interface alive; the request keeps Android interested in the network. Neither proves that tethering selected it.

There is a third lifetime to check. Android accepts a Binder (an Android interprocess reference) as the test network's lifetime token. `createTestNetworkHandle` uses the connectivity service's Binder in `system_server`, not a Binder belonging to either replaceable process. Otherwise losing that process could tear down the published network even with the duplicate descriptor still open. This token is not the session token below.

When reading `RouteHold` in the [UserService][service], ask **who can keep the route alive right now?**

- `Local`: this service created the TUN and can attach an engine.
- `Borrowed`: a replacement service has its own duplicate of a daemon-held TUN. It can keep traffic blocked and monitor the upstream. The next launch rebuilds the network before forwarding.
- `CoreOnly`: the service could not keep a local hold. The original daemon remains the owner. Do not transfer that responsibility to a new Binder or release the old hold before shutdown is confirmed.

### Which update is current?

Three identities prevent stale callbacks from undoing newer work:

1. **Session token**: one sharing session, from Start through Stop. The hotspot prefix records the mode. A pending command is not permission to start another session. [Backup and restore][backup] removes this key from the export copy and puts the current local value into the import copy before replacing settings. Otherwise the next VPN Stop could miss the still-running worker.
2. **Launch ID**: one running main-core configuration. A profile switch changes this even when the session and interface stay the same. The lease checks it before supplying a configuration and again when work crosses process boundaries.
3. **Apply request ID**: one outstanding delivery of that launch. A late acknowledgement from an old binding must not cancel recovery on a new one.

### Review the control flow

The [AIDL interfaces][aidl] describe calls between processes. Start, Stop and status reads wait for a result off the UI thread. A one-way lifecycle message only queues work. A status notification tells the UI to read again; it does not carry the new state.

1. **Start.** The ViewModel requests a snapshot from the running VPN, writes a pending intent, and calls `startRouting`. The service reads the configuration over the lease. It records and stops existing downstreams before replacing their upstream. Android can otherwise leave them on their previous route.
2. **Publish.** In `createRoutingLocked`, the service requests the test-network preference. In `createTestNetwork`, it creates the TUN, **shares the duplicate with the daemon before publication**, registers its own request and calls `setupTestNetwork`. Only after Android publishes the matching interface can the service start the engine. Publication proves the network exists, not that tethering uses it.
3. **Restore.** Resume only observed or deliberately paused downstreams, plus a requested initial hotspot. An acknowledgement of Start is not sufficient. Check the active interface list, actual upstream name and whether the monitor rejected the route during the attempt.
4. **Change profile.** [CoreServiceManager][core-manager] delegates the VPN-specific ordering to [TetheringCoreLifecycle][core-lifecycle]. Reuse the local TUN if DNS and IPv6 are unchanged and the new engine can attach. Otherwise confirm downstream shutdown, rebuild and restore. A slow old launch may not overwrite a newer one.
5. **Stop sharing.** The ViewModel records a pending Stop. Only confirmed shutdown permits release of the route and preference. If Start was still in flight and the callback cache never showed On, an independent post-Stop snapshot is needed. If the answer is uncertain, retain the route and let the user retry Stop. Do not interpret a timeout as an empty list.

The [restart gate][core-lifecycle] waits for native teardown, not just the Android stop request. Cancellation or failure must not count as successful teardown. See the [lifecycle tests][test-lifecycle].

## Failure and recovery

| Event | Expected behavior | Where to look |
| --- | --- | --- |
| User stops VPN, or launch is superseded | Stop the secondary engine. Keep the TUN, network request and clients. If the notification is missed, the existing two-second health check also verifies the applied launch. | `pauseForCoreRestartLocked`, `setRoutingActiveLocked` |
| Daemon dies | Its Binder death recipient pauses the worker. If no local hold exists, request downstream shutdown immediately. | `watchCoreLifetimeLocked` |
| Shizuku or its UserService dies | The daemon keeps the network. With the VPN running, replay the launch after reconnection. With it stopped, reclaim a matching hold without starting a worker. | [Binding][connection], [core sync][core-sync], `reconcileRouting` |
| Android delays Binder delivery | Returning to the app triggers reconciliation. On API 34+ the daemon can request a fresh provider reply for a running launch. | [Foreground recovery][foreground] |
| Both network owners disappear before either can recover | No descriptor or privileged monitor remains. Android may select an ordinary upstream. **Turn off tethering in Android settings.** | Outside the protection available to an unprivileged app |

### Why a paused session is not an idle service

The service tracks what work is allowed separately from whether packets are flowing. A checked switch can own a stopped engine. The saved user command, the service's `RoutingIntent` and the status shown on screen answer different questions.

| Service intent | What may happen next |
| --- | --- |
| `FRESH` | A new process can adopt a matching saved session or accept a manual Start. |
| `MANAGED` | A matching new launch can resume routing, including after a pause. Stop is available even if the engine failed. |
| `RECOVERY_PENDING` | Retry recovery for the same session. The old network may still protect clients. |
| `RECOVERY_ROLLED_BACK` | Recovery may retry, but the previous network was already cleaned up. Do not stop unrelated sharing again on its behalf. |
| `STOP_PENDING` or `DESTROYING` | Finish shutdown. An old launch must not restart forwarding. |
| `IDLE` | A manual Start is allowed. Delayed recovery messages cannot undo a completed Stop. |
| `EXITING` | Do not adopt another lease. |

The [sync receiver][sync-receiver] checks the saved token before dispatch. After a VPN stop, the daemon can still hand off its network to a replacement service. `reconcileRouting` accepts a matching retained hold without authorizing an engine. This is why the receiver for recovery requests lives as long as the daemon, not just the VPN service.

### When Android picks the wrong upstream

An upstream callback and an interface-list callback are separate events. A missing upstream while Android is selecting one is not evidence of a route. If Android reports a network but its interface cannot be resolved, the monitor treats it as unverified. A resolved interface must match **this** TUN, not just have a `testtun` prefix.

The monitor dispatches emergency stops outside the lifecycle lock, so it need not wait for native startup or a configuration read. It targets active and in-flight sharing types. If Android briefly selects a wrong interface and then reports the correct one, the rejection counter still invalidates the overlapping Start.

There are three different reasons to retry:

| Situation | Response |
| --- | --- |
| Android chose the wrong upstream during Start | Stop the affected type before retrying. Allow up to five retries, 500 ms apart. On retries 2 and 4 the service may replace the network only if this is the sole target and **all** sharing types are off with no pending operations. |
| Android has not confirmed an emergency Stop | Check three times at 500 ms intervals, then every five seconds. The slower loop sends another Stop only while protection is missing. A delayed reply belongs to the original attempt. A lost reply alone must not block a new Start forever once Android confirms Off. |
| The interface list is unavailable while restoring known types | Defer the restore for up to four further checks, 500 ms apart. A newer launch or shutdown cancels the old work. An unavailable list does not mean nothing is connected. |

### Where protection ends

Android reports a routing decision **after** making it. Traffic could escape before the stop takes effect. The monitor cannot guarantee zero leaked packets, enforce a firewall rule or compensate for missing platform callbacks. `eth0` is only an example: even a different test TUN is unacceptable.

The surviving owner can retain a dead route, but only the shell service can observe and stop Android tethering. If both holders disappear before recovery, or Android stops honoring the route, do not rely on the previous status. Turn off sharing in Android settings.

## What traffic goes through Xray?

[Launch configuration][config] comes from the running VPN, not settings edited since it started. A launch can be used for tethering only in VPN mode. The two backends do not share all runtime state.

| Behavior | HEV | Native Xray TUN |
| --- | --- | --- |
| Forwarding | Separate HEV worker connects to the main core's local SOCKS inbound. Requires a working SOCKS listener. | A second Xray controller reads the TUN directly. No local SOCKS listener is required. |
| Configuration | [HEV settings][hev-config] captured at launch, including MTU, timeouts and authentication. Worker liveness does not prove SOCKS reachability. | Keep TUN inbounds only to avoid binding the main core's listener ports. Preserve the other JSON sections. |
| Routing | Shares the main core's runtime decisions. | Same rules, separate connections, DNS caches and balancer probes. A policy group may choose a different member. |

An explicit direct outbound in the profile is still direct. A client on the other end of a USB cable has no Android app UID the phone can look up. Do not rely on process-specific rules to protect that client. Check the effective generated rules as well as the saved settings, particularly mixed process/domain rules. Custom inbound tags, custom listeners and client-side encrypted DNS can change outcomes.

### DNS and IPv6

- The TUN advertises the VPN DNS IPs from `SettingsManager.getVpnDnsServers()`. With Local DNS on, generated port-53 rules send the relevant inbound (`socks` or `tun`) to `dns-out`. With it off, resolver addresses are ordinary routed destinations. Android provides the downstream DNS service.
- **Enable IPv6** requests a synthetic /64. When no IPv6 resolver is configured the service appends an [IPv6 DNS hint][app-config] after the configured servers. It is not a separate running resolver.
- Android decides whether to advertise that prefix. The UI checks for an address from the /64 on each real downstream. “IPv4 + IPv6” describes prefix setup, not a successful client request. **Prefer IPv6** influences normal address selection, not prefix delegation or proxy support.

### Files and permissions

Treat the shell service as trusted: the native configuration can include server credentials. The UI receives metadata, not the full engine configuration or serialized SOCKS credentials. The shell reads the configuration through a descriptor from the daemon. HEV opens a descriptor path on its own thread; the temporary filename is removed **before** writing YAML. The file remains open until the worker stops.

The native engine needs app-private geodata. The daemon supplies one inventory (name, size and modification time) plus read-only descriptors. The shell stages files under `/data/local/tmp/v2rayng-tethering-assets` with owner-only permissions and reuses a matching inventory. This is a metadata cache, not an integrity check. Other processes with the same shell identity remain trusted. Do not log credentials, asset contents or raw configurations.

## Compatibility

Android 13 (API 33) is the feature minimum, not the app minimum. Check the [default gate][bools], [API 33 override][bools33], [manifest][manifest] and [phone drawer][drawer]. There is no TV entry. Shizuku alone does not provide the upstream selection behavior this feature needs on API 30–32.

On newer Android versions, shell permissions, carrier entitlement and device policy can still prevent sharing. Some phones cannot use Wi-Fi as a client and host a hotspot [at the same time][wifi-concurrency]. [Error 5][tethering-api] means an internal error; it does not identify Wi-Fi as the cause. Avoid running another VPN hotspot, root forwarding tool or developer test network alongside this feature.

Use [the legacy adapter][compat] on API 33–35 and [the typed adapter][api36] on API 36+. Both feed the same monitor and require the same postconditions. A typed manager does not make every operation public.

| Dependency | Location / why | Exact migration or removal condition |
| --- | --- | --- |
| API 33–35 tethering lookup, request, start/stop, callback and interface reflection | `TetheringPlatformCompat` plus service lookup | Remove legacy branches when the feature stops supporting APIs below 36; retain shared helpers still used by the typed path. |
| Typed tethering requests and callbacks | `TetheringApi36`, reached through `usesPublicTetheringApi()` | Keep above-minimum types isolated so older supported devices never load an incompatible path. |
| `onUpstreamChanged(Network?)` on the typed callback | Hidden callback member with `@Keep`, matching the framework binary signature; not a Kotlin `override` against the current SDK | Replace with a normal `override` when the compile SDK exposes it. Remove only if upstream identity ceases to be part of protection. Validate shrinker behavior when changing it. |
| Test-network create/setup/teardown | `ShizukuTetheringService` reflection | Public replacements must provide equivalent descriptor and lifetime-token semantics on every supported feature API. |
| `setPreferTestNetworks(boolean)` | Service reflection on every supported API | A public equivalent must provide the same upstream opt-in everywhere supported, or the design must stop using test networks. |
| `TRANSPORT_TEST` numeric value in the request | Shared request builder and narrow `WrongConstant` suppression | Use a public constant when exposed, or delete the request when no longer using test networks. |
| CIDR `LinkAddress` construction | `createLinkAddress()` reflection | A public equivalent must exist on every supported feature API. |
| Shell-attributed `ContextImpl` construction | [ShellContextCompat][shell-context] | Android/Shizuku supplies a public equivalent whose operation package is shell across supported versions. |
| Foreground Binder request on API 34+ | `ShizukuForegroundRecovery` and core sync | Minimum supported Shizuku reliably delivers replacement Binders to cached non-provider processes across supported Android versions. |

Bump `USER_SERVICE_VERSION` when changing the service or AIDL, including local rebuilds. Shizuku can outlive the APK. Keep the version guard and test a replacement with a live session. A saved hotspot intent alone must not create an invisible session after reboot when neither the hotspot nor a held route exists.

## Two regression checks

Use a disposable phone emulator or test device. For the restore check, **make the backup with sharing off before starting the test**. Follow [setup](#setup-and-status), start the hotspot and note the selected interface. Repeat the observations below at each transition. These are developer diagnostics; the app uses callbacks, not `dumpsys` output.

```sh
adb shell dumpsys tethering
adb shell dumpsys connectivity
adb shell ps -A
adb logcat -d -s ShizukuTethering
```

Look for a tethered downstream such as `wlan0` and the **current upstream** in the tethering dump. Compare that name with the test network in the connectivity dump and the UI. Seeing a `testtun` in the connectivity dump alone proves nothing about which route Android selected.

### 1. Shizuku restarts while the VPN is stopped

1. Stop the main VPN, **not** the hotspot. Check the worker stopped and the hotspot still uses the original test TUN.
2. Return home and restart Shizuku. If Android deferred delivery, bring v2rayNG forward. Confirm a new `:shizuku_tethering` process exists and the hotspot still uses the original TUN. No worker should start yet.
3. Background the app and let Android reclaim its cached processes. On a test emulator, `adb shell am kill --user 0 com.v2ray.ang` asks Android to do this. Check that `:daemon` really disappeared and the shell service survived. If the daemon is still alive, the handoff has not been tested.
4. Check the hotspot **again**. Switching to the physical upstream here is the regression. Restart the VPN. A new TUN name is now acceptable if Android selects the new owned interface.

### 2. Settings are restored while sharing is active

1. Use native Xray TUN and an active hotspot. Restore the backup made with sharing off, then return to the main screen.
2. Check the old native worker stops and the replacement uses the restored launch. If the backup selects HEV, expect HEV instead of a second native Xray start.
3. Stop the main VPN. The worker must stop, the test TUN must remain selected and the UI should report blocked. A worker still serving the old profile is the regression. Restart the VPN and check synchronization again.
4. As a separate compatibility case, restore an older archive containing another session's token. The local session must still respond to Stop. The backup code must not import authority over someone else's session.

### Complete the review

- Read the JVM tests for [intent reconciliation][test-intent], [recovery acknowledgements][test-sync], [upstream changes][test-monitor], [emergency stops][test-stops], [deferred restoration][test-restore], [configuration][test-config] and [switch state][test-ui]. Run `./gradlew :app:testPlaystoreDebugUnitTest :app:assemblePlaystoreDebug` from `V2rayNG/`.
- Exercise API 33–35 and 36+ with both backends. Test a hotspot already enabled in Android, a fast Start/Stop, a profile switch, a DNS or IPv6 change, an isolated service death, revoked permission and a denied Stop. On older Android check that navigation is absent.
- Use a real phone with USB and Wi-Fi clients. Compare known direct, proxy and blocked destinations, IPv4 and IPv6, DNS with Local DNS on and off, and continuous requests during handover. Observe traffic at the client or controlled destination. A selected interface in `dumpsys` cannot prove egress, DNS behavior or the absence of transient leaks.
- Distinguish an Android callback timeout from an empty result. Binding and upstream selection each have a five-second budget, downstream state and callbacks ten seconds, and network publication fifteen seconds. These are individual waits, not a deadline for the full operation.

[snapshot]: V2rayNG/app/src/main/java/com/v2ray/ang/dto/HotspotRoutingSnapshot.kt
[aidl]: V2rayNG/app/src/main/aidl/com/v2ray/ang/shizuku
[config]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/HotspotRoutingConfig.kt
[core-sync]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringCoreSync.kt
[sync-receiver]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/ShizukuRoutingSyncReceiver.kt
[service]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/ShizukuTetheringService.kt
[compat]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringPlatformCompat.kt
[api36]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringApi36.kt
[viewmodel]: V2rayNG/app/src/main/java/com/v2ray/ang/vm/ShizukuViewModel.kt
[screen]: V2rayNG/app/src/main/java/com/v2ray/ang/ui/mobile/TetheringScreen.kt
[core-manager]: V2rayNG/app/src/main/java/com/v2ray/ang/core/CoreServiceManager.kt
[core-lifecycle]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringCoreLifecycle.kt
[foreground]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/ShizukuForegroundRecovery.kt
[hev-config]: V2rayNG/app/src/main/java/com/v2ray/ang/service/HevTunnelConfig.kt
[app-config]: V2rayNG/app/src/main/java/com/v2ray/ang/AppConfig.kt
[manifest]: V2rayNG/app/src/main/AndroidManifest.xml
[drawer]: V2rayNG/app/src/main/java/com/v2ray/ang/ui/mobile/main/component/MainDrawer.kt
[bools]: V2rayNG/app/src/main/res/values/bools.xml
[bools33]: V2rayNG/app/src/main/res/values-v33/bools.xml
[test-config]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/HotspotRoutingConfigTest.kt
[test-sync]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/TetheringCoreSyncTest.kt
[test-monitor]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/TetheringUpstreamMonitorTest.kt
[test-ui]: V2rayNG/app/src/test/java/com/v2ray/ang/ui/TetheringUiStateTest.kt
[test-intent]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/TetheringSyncIntentTest.kt
[test-stops]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/TetheringEmergencyStopsTest.kt
[test-restore]: V2rayNG/app/src/test/java/com/v2ray/ang/shizuku/DeferredTetheringRestoreTest.kt
[shizuku-api]: https://github.com/RikkaApps/Shizuku-API
[vpn-api]: https://developer.android.com/reference/android/net/VpnService
[test-network-api]: https://android.googlesource.com/platform/packages/modules/Connectivity/+/311feaff8b4a66b0c8a7bc5ed72f916d666c683e/framework/src/android/net/TestNetworkManager.java
[tethering-api]: https://developer.android.com/reference/android/net/TetheringManager#TETHER_ERROR_INTERNAL_ERROR
[wifi-concurrency]: https://source.android.com/docs/core/connect/wifi-sta-ap-concurrency
[hold]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringNetworkLease.kt
[connection]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringServiceConnection.kt
[intent]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/TetheringSyncIntent.kt
[backup]: V2rayNG/app/src/main/java/com/v2ray/ang/vm/BackupViewModel.kt
[setup]: https://shizuku.rikka.app/guide/setup/
[shell-context]: V2rayNG/app/src/main/java/com/v2ray/ang/shizuku/ShellContextCompat.kt
[test-lifecycle]: V2rayNG/app/src/test/java/com/v2ray/ang/core/TetheringCoreLifecycleTest.kt
