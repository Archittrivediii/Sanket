package org.sanket.rangetest

import java.time.Instant

/** What was heard of one message. */
data class HeardMessage(
    val firstCopySeconds: Int,
    val firstHeardAtMs: Long,
    val copies: Int = 0,
    val rssiSum: Int = 0,
    val rssiSamples: Int = 0,
    val bestRssi: Int? = null,
    val worstRssi: Int? = null,
) {
    val averageRssi get() = if (rssiSamples == 0) null else rssiSum / rssiSamples

    fun plusCopy(rssi: Int) = if (rssi == RSSI_UNAVAILABLE) copy(copies = copies + 1) else copy(
        copies = copies + 1,
        rssiSum = rssiSum + rssi,
        rssiSamples = rssiSamples + 1,
        bestRssi = maxOf(bestRssi ?: rssi, rssi),
        worstRssi = minOf(worstRssi ?: rssi, rssi),
    )

    private companion object {
        const val RSSI_UNAVAILABLE = 127
    }
}

/** What was heard of one run of 20 messages from one phone. */
data class HeardRun(
    val senderTag: Int,
    val runId: Int,
    val setup: RunSetup,
    val messages: Map<Int, HeardMessage> = emptyMap(),
) {
    val receivedCount get() = messages.size
    val latestMessage get() = messages.keys.max()
}

data class SentMessage(
    val runId: Int,
    val setup: RunSetup,
    val message: Int,
    val startedAtMs: Long,
    val sendErrors: Int = 0,
)

data class PhoneInfo(val tag: Int, val model: String, val androidVersion: String)

/** Counts received frames. Call it from one thread. */
class Tally {
    private val byRun = LinkedHashMap<Pair<Int, Int>, HeardRun>()
    val runs: List<HeardRun> get() = byRun.values.toList()

    fun add(frame: TestFrame, rssi: Int, atMs: Long) {
        val key = frame.senderTag to frame.runId
        val run = byRun[key] ?: HeardRun(frame.senderTag, frame.runId, frame.setup)
        val heard = run.messages[frame.message] ?: HeardMessage(frame.elapsedSeconds, atMs)
        byRun[key] = run.copy(messages = run.messages + (frame.message to heard.plusCopy(rssi)))
    }

    fun clear() = byRun.clear()
}

fun Int.hex4() = "%04X".format(this)

private val CSV_HEADER = listOf(
    "direction", "run", "sender_tag", "this_tag", "this_phone", "android", "condition", "distance_m", "mode",
    "message", "received", "first_copy_s", "copies", "rssi_avg", "rssi_best", "rssi_worst", "time_utc", "send_errors",
)

/**
 * One row per message. A received run always lists all 20, so misses are visible. The sender's
 * "sent" rows show a run that the other phone never heard, or one that was stopped early.
 */
fun buildCsv(phone: PhoneInfo, heard: List<HeardRun>, sent: List<SentMessage>): String {
    fun row(
        direction: String, runId: Int, sender: Int, setup: RunSetup, message: Int,
        received: String, result: HeardMessage?, atMs: Long?, sendErrors: Int?,
    ): List<Any?> = listOf(
        direction, runId.hex4(), sender.hex4(), phone.tag.hex4(), phone.model, phone.androidVersion,
        setup.condition.name.lowercase(), setup.distanceMetres, if (setup.longRange) "long-range" else "normal",
        message, received, result?.firstCopySeconds, result?.copies,
        result?.averageRssi, result?.bestRssi, result?.worstRssi,
        atMs?.let { Instant.ofEpochMilli(it) }, sendErrors,
    )

    val rows = heard.flatMap { run ->
        (1..MESSAGES_PER_RUN).map { number ->
            val result = run.messages[number]
            row(
                "received", run.runId, run.senderTag, run.setup, number,
                if (result == null) "no" else "yes", result, result?.firstHeardAtMs, null,
            )
        }
    } + sent.map { row("sent", it.runId, phone.tag, it.setup, it.message, "", null, it.startedAtMs, it.sendErrors) }

    return (listOf<List<Any?>>(CSV_HEADER) + rows).joinToString("\r\n", postfix = "\r\n") { cells ->
        cells.joinToString(",") { csvCell(it?.toString().orEmpty()) }
    }
}

private fun csvCell(text: String) =
    if (text.any { it in ",\"\r\n" }) "\"" + text.replace("\"", "\"\"") + "\"" else text
