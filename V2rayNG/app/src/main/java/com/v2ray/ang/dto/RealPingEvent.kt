package com.v2ray.ang.dto

sealed class RealPingEvent {

    /** Periodic progress update while the batch is still running. */
    data class Progress(val text: String) : RealPingEvent()

    /** A single server result is available. */
    data class Result(val guid: String, val delayMillis: Long) : RealPingEvent()

    /** Only failures observed by this batch are eligible for automatic removal. */
    data class Finish(val status: String, val failedGuids: Set<String>) : RealPingEvent()
}

