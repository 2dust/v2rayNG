package com.v2ray.ang.shizuku

import android.os.Parcel
import android.os.Parcelable

enum class TetheringMode {
    USB, HOTSPOT;

    fun sessionToken(id: String): String = if (this == HOTSPOT) HOTSPOT_PREFIX + id else id

    companion object {
        private const val HOTSPOT_PREFIX = "hotspot:"

        // The token already survives process replacement, including a pending Stop. Older
        // versions used bare UUIDs for routing without a dedicated hotspot mode.
        fun fromSessionToken(token: String): TetheringMode = if (token.startsWith(HOTSPOT_PREFIX)) HOTSPOT else USB
    }
}

/** The shell-side tethering status returned to the UI in one Binder call. */
data class TetheringStatusSnapshot(
    val routingState: Int,
    val routingDetail: String,
    val activeTetheringTypes: Int,
    val ipv6TetheringTypes: Int,
    val warning: Int,
    val mode: TetheringMode? = null,
    val upstreamMatchesTestTun: Boolean = false,
    val hotspotStartQueued: Boolean = false,
) : Parcelable {
    private constructor(parcel: Parcel) : this(
        routingState = parcel.readInt(),
        routingDetail = parcel.readString().orEmpty(),
        activeTetheringTypes = parcel.readInt(),
        ipv6TetheringTypes = parcel.readInt(),
        warning = parcel.readInt(),
        mode = TetheringMode.entries.getOrNull(parcel.readInt()),
        upstreamMatchesTestTun = parcel.readInt() != 0,
        hotspotStartQueued = parcel.readInt() != 0,
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(routingState)
        parcel.writeString(routingDetail)
        parcel.writeInt(activeTetheringTypes)
        parcel.writeInt(ipv6TetheringTypes)
        parcel.writeInt(warning)
        parcel.writeInt(mode?.ordinal ?: -1)
        parcel.writeInt(if (upstreamMatchesTestTun) 1 else 0)
        parcel.writeInt(if (hotspotStartQueued) 1 else 0)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<TetheringStatusSnapshot> {
        override fun createFromParcel(parcel: Parcel) = TetheringStatusSnapshot(parcel)

        override fun newArray(size: Int): Array<TetheringStatusSnapshot?> = arrayOfNulls(size)
    }
}
