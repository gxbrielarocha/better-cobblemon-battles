package net.battlepanel

import net.minecraft.client.MinecraftClient
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Optional trace of stat stage messages, for bug reports.
 *
 * Writes nothing unless "Debug: Export Calculation Data" is switched on, and stops
 * at [MAX_BYTES] so a long session can never fill the disk.
 */
object StatTraceLog {
    private const val MAX_BYTES = 1_000_000L
    private val timestampFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val writeLock = Any()

    fun append(message: String) {
        if (!PanelConfig.debugDumpEnabled) return
        val line = "[${LocalDateTime.now().format(timestampFormatter)}] $message${System.lineSeparator()}"
        synchronized(writeLock) {
            runCatching {
                val path = MinecraftClient.getInstance().runDirectory.toPath().resolve("logs").resolve("battle-panel-stat-trace.log")
                Files.createDirectories(path.parent)
                if (Files.exists(path) && Files.size(path) > MAX_BYTES) return
                Files.writeString(path, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
        }
    }
}
