package com.v2ray.ang.shizuku

import android.net.ConnectivityManager
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable

/** One copy of the protected TUN descriptor and the interface it keeps alive. */
data class TetheringNetworkLease(val token: String, val interfaceName: String, val tun: ParcelFileDescriptor) : Parcelable {
    override fun describeContents() = Parcelable.CONTENTS_FILE_DESCRIPTOR

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(token)
        parcel.writeString(interfaceName)
        tun.writeToParcel(parcel, flags)
    }

    companion object CREATOR : Parcelable.Creator<TetheringNetworkLease> {
        override fun createFromParcel(parcel: Parcel) =
            TetheringNetworkLease(
                requireNotNull(parcel.readString()),
                requireNotNull(parcel.readString()),
                ParcelFileDescriptor.CREATOR.createFromParcel(parcel),
            )

        override fun newArray(size: Int): Array<TetheringNetworkLease?> = arrayOfNulls(size)
    }
}

/** A process retains the selected test network with both a descriptor and a network request. */
internal class HeldTetheringNetwork(
    val lease: TetheringNetworkLease,
    private val manager: ConnectivityManager,
) {
    private val callback = ConnectivityManager.NetworkCallback()

    init {
        try {
            manager.requestNetwork(TetheringPlatformCompat.testNetworkRequest(), callback)
        } catch (error: Exception) {
            runCatching { lease.tun.close() }
            throw error
        }
    }

    fun release() {
        runCatching { manager.unregisterNetworkCallback(callback) }
        runCatching { lease.tun.close() }
    }
}
