# Reviewing rootless tethering

**Start with the failure case.** A laptop is using the phone's hotspot. The user stops the VPN, not the hotspot. The phone may go back to mobile data. The laptop must not. Its traffic should still enter the same virtual interface, now with nothing reading packets. When a new VPN launch is ready, forwarding can resume.

This guide follows that connection. For a shorter review, read [the packet path](#the-packet-path), [who keeps it alive](#who-keeps-it-alive) and [the two regression checks](#two-regression-checks). For platform changes see [compatibility](#compatibility).

## The packet path

Android normally forwards traffic from a **downstream** (USB, Wi-Fi hotspot, etc.) to an **upstream** (often mobile data or Wi-Fi). This forwarded traffic is not simply another app using the phone's [VPN][vpn-api]. Starting a VPN on the phone is not enough.

[Shizuku][shizuku-api] lets a user authorize a small service to run separately with Android shell privileges. The normal app does not become root. The service asks Android to create a [test network][test-network-api]. Despite its name, this is a real network with a kernel TUN interface. Android chooses the name, such as `testtun12`. A TUN supplies IP packets to a program through a file descriptor.

```text
client → Android tethering → testtunN → HEV → local SOCKS → main Xray
                                       or
                                     → second Xray → configured outbounds
```

Android still owns Wi-Fi, USB, DHCP, NAT, forwarding and client-side DNS service. The shell asks Android to **prefer** test networks. That is a global preference, not a firewall or a binding to this particular TUN. The service must independently check what Android chose. Another VPN, a developer test network, OEM restrictions or carrier policy can interfere.

### What the two switches do

- **USB routing** prepares the protected route. Enable the actual USB connection in Android settings with a cable attached. No USB client is required to prepare it.
- **Wi-Fi hotspot** prepares the same route and asks Android to start a hotspot. It is not an extra switch on top of USB mode.
- Only one mode owns a session. Both protect Android tethering as a whole, including other already active types. Turning the owning switch off stops active downstreams before releasing the route. It does **not** stop the phone VPN. Do not expect an existing hotspot to return to direct internet as part of cleanup.

The [screen][screen] distinguishes an active engine from an active *downstream*. “Routed” needs the observed upstream to match the owned interface. “Blocked” means the TUN still matches but the engine is paused. Unknown or mismatched status is not proof of protection. When Android has not confirmed an emergency stop, follow the inline warning and turn off sharing in Android settings.

## Who keeps it alive

| Process | Owns | Why it matters |
| --- | --- | --- |
| UI | [ViewModel][viewmodel], shared [binding][connection], [sync receiver][sync-receiver], saved [intent][intent] | Closing the screen does not end a session. The UI can be recreated. |
| App `:daemon` | Main VPN, [launch snapshot][snapshot], [core lease][core-sync] and duplicate [network hold][hold] | Can retain the TUN when Shizuku disappears. A living daemon need not have a running VPN. |
| Shell UserService | [Tethering control][service], test network, secondary engine and upstream monitor | Can retire the engine while holding the network if the daemon dies. |

The two holds are deliberate redundancy. Each retains a descriptor **and** a network request. Keeping a file open alone does not guarantee Android will keep selecting that network. A replacement service can **borrow** a duplicate to protect a paused connection, but cannot use that borrowed handle as a new locally managed engine. If duplication fails, the old owner stays responsible until shutdown is confirmed.

Three identities prevent stale callbacks from undoing newer work:

1. **Session token**: one user's Start through Stop. The hotspot prefix records the mode. A pending Start or Stop is not permission to start a new session. A [backup][backup] is portable; this token is not. Only the staged settings copy is edited for export and restore.
2. **Launch ID**: one running main-core configuration. A profile switch changes this even when the session and interface stay the same. The lease checks it before supplying a configuration and again when work crosses process boundaries.
3. **Apply request ID**: one outstanding delivery of that launch. A late acknowledgement from an old binding must not cancel recovery on a new one.

### Review the control flow

Read the [AIDL][aidl] first. Start, Stop and status reads wait for a result off the UI thread. A one-way lifecycle message only queues work. Likewise a status notification asks the UI to read again; it is not itself a snapshot.

1. **Start.** The ViewModel requests a snapshot from the running VPN, writes a pending intent, and calls `startRouting`. The service reads the configuration over the lease. It records and stops existing downstreams before replacing their upstream. Android can otherwise leave them on their previous route.
2. **Publish.** Follow `createRoutingLocked`: set the test-network preference, create the TUN, wait for the matching network, share a hold with the daemon and start the selected engine. The [service][service] serializes ordinary lifecycle work. A failed creation rolls back its partial resources.
3. **Restore.** Resume only observed or deliberately paused downstreams, plus a requested initial hotspot. An acknowledgement of Start is not sufficient. Check the active interface list, actual upstream name and whether the monitor rejected the route during the attempt.
4. **Change profile.** [CoreServiceManager][core-manager] delegates the VPN-specific ordering to [TetheringCoreLifecycle][core-lifecycle]. Reuse the local TUN if DNS and IPv6 are unchanged and the new engine can attach. Otherwise confirm downstream shutdown, rebuild and restore. A slow old launch may not overwrite a newer one.
5. **Stop sharing.** The ViewModel records a pending Stop. Only confirmed shutdown permits release of the route and preference. If Start was still in flight and the callback cache never showed On, an independent post-Stop snapshot is needed. If the answer is uncertain, retain the route and let the user retry Stop. Do not interpret a timeout as an empty list.

## What happens when something fails?

| Event | Expected behavior | Where to look |
| --- | --- | --- |
| User stops VPN, or launch is superseded | Stop the secondary engine. Keep the TUN, network request and clients. If the notification is missed, the existing two-second health check also verifies the applied launch. | `pauseForCoreRestartLocked`, `setRoutingActiveLocked` |
| Daemon dies | Its Binder death recipient pauses the worker. If no local hold exists, request downstream shutdown immediately. | `watchCoreLifetimeLocked` |
| Shizuku or its UserService dies | The daemon keeps the network. With the VPN running, replay the launch after reconnection. With it stopped, reclaim a matching hold without starting a worker. | [Binding][connection], [core sync][core-sync], `reconcileRouting` |
| Android delays Binder delivery | Returning to the app triggers reconciliation. On API 34+ the daemon can request a fresh provider reply for a running launch. | [Foreground recovery][foreground] |
| Both network owners disappear before either can recover | No descriptor or privileged monitor remains. Android may select an ordinary upstream. **Turn off tethering in Android settings.** | Outside the protection available to an unprivileged app |

In the service, `FRESH` means a new process that may inherit work. `IDLE` means this process completed shutdown; it must reject old launches. `MANAGED` includes a paused engine. `RECOVERY_PENDING` may still hold the previous network; `RECOVERY_ROLLED_BACK` has already performed cleanup. `STOP_PENDING` and `DESTROYING` must finish shutdown, not resume forwarding. `EXITING` cannot adopt a lease.

### When Android picks the wrong upstream

An upstream callback and an interface-list callback are separate events. A missing upstream while Android is selecting one is not evidence of a route. If Android reports a network but its interface cannot be resolved, the monitor treats it as unverified. A resolved interface must match **this** TUN, not just have a `testtun` prefix.

The monitor dispatches emergency stops independently of the lifecycle lock, so slow engine startup cannot hold up the safety response. It issues stops for active and in-flight types. A late reply belongs only to its original attempt. After three quick checks it rechecks every five seconds and retries while the route is unsafe. The user need not stay on this screen.

Do not confuse those **Stop** checks with **Start** retries. A wrong upstream during Start gets up to five retries after cleanup, with a 500 ms pause. On retries two and four the service can replace an idle test network to give Android a fresh choice. It never does this for one client while another downstream still needs the route. No retry bypasses the upstream check.

**Limit:** the callback reports a decision Android already made. A client could send traffic before the stop takes effect. The monitor cannot promise a zero-packet leak window, enforce a firewall rule, or compensate for an OEM that omits callbacks. `eth0` is just one example of a wrong interface; the check is not emulator-specific.

## What traffic goes through Xray?

[Launch configuration][config] comes from the running VPN, not settings edited since it started. A launch can be used for tethering only in VPN mode. The two backends do not share all runtime state.

| | HEV | Native Xray TUN |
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

The UI receives metadata, not the full engine configuration or serialized SOCKS credentials. The shell reads the configuration through a descriptor from the daemon. HEV opens a descriptor path on its own thread; the temporary filename is removed **before** writing YAML. The file remains open until the worker stops.

The native engine needs app-private geodata. The daemon supplies one inventory (name, size and modification time) plus read-only descriptors. The shell stages files under `/data/local/tmp/v2rayng-tethering-assets` with owner-only permissions and reuses a matching inventory. This is a metadata cache, not an integrity check. Other processes with the same shell identity remain trusted. Do not log credentials, asset contents or raw configurations.

## Compatibility

Android 13 (API 33) is the feature minimum, not the app minimum. Check the [default gate][bools], [API 33 override][bools33], [manifest][manifest] and [phone drawer][drawer]. There is no TV entry. Shizuku alone does not give API 30–32 the required upstream preference. Newer versions and OEMs can still restrict shell permissions or differ in Wi-Fi station/hotspot [concurrency][wifi-concurrency]. [Error 5][tethering-api] is a generic internal error, not proof that Wi-Fi must be disabled.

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
| Shell-attributed `ContextImpl` construction | `ShellContextCompat` | Android/Shizuku supplies a public equivalent whose operation package is shell across supported versions. |
| Foreground Binder request on API 34+ | `ShizukuForegroundRecovery` and core sync | Minimum supported Shizuku reliably delivers replacement Binders to cached non-provider processes across supported Android versions. |

Bump `USER_SERVICE_VERSION` when changing the service or AIDL, including local rebuilds. Shizuku can outlive the APK. Keep the version guard and test a replacement with a live session. A saved hotspot intent alone must not create an invisible session after reboot when neither the hotspot nor a held route exists.

## Two regression checks

Use a disposable phone emulator or test device. Start a VPN, authorize Shizuku from **Tethering → Request permission**, then enable the hotspot. Inspect the downstream, selected upstream and both engine lifetimes. Do not infer success from a switch alone.

```sh
adb shell dumpsys tethering
adb shell dumpsys connectivity
adb shell ps -A
adb logcat -s ShizukuTethering
```

1. **Paused handoff.** Stop the main VPN, leave the hotspot on and return home. Restart Shizuku. Bring the app forward if Binder delivery was deferred. Verify that the replacement service reports blocked on the original TUN. Allow Android to reclaim the cached daemon and confirm it really exited. The hotspot must still be blocked. Restart the VPN and verify recovery on an owned TUN.
2. **Restore while connected.** Create a backup before enabling sharing. With native tethering active, restore that backup and return to the main screen. Verify that the old worker stops, the new launch synchronizes and the next main Stop blocks clients. Restart and verify forwarding can resume. Also restore an older archive containing a foreign session token: it must not replace the local session.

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
