package com.v2ray.ang.shizuku;

import android.os.ParcelFileDescriptor;
import com.v2ray.ang.shizuku.TetheringNetworkLease;

/** Exposes private core inputs and keeps the protected test network alive. */
interface ICoreTetheringLease {
    ParcelFileDescriptor openEngineConfig(String launchId);
    boolean isCurrentLaunch(String launchId);
    void holdTestNetwork(in TetheringNetworkLease network);
    void releaseTestNetwork(String token);
    String assetFingerprint();
    String[] listAssetFiles();
    ParcelFileDescriptor openAssetFile(String name);
    @nullable TetheringNetworkLease duplicateTestNetwork();
    oneway void confirmRoutingLaunch(String token, String launchId, String applyRequestId);
    oneway void reportInitialHotspotRollback(String token, boolean stopped);
}
