package com.blindassist.adapter.pico

import android.util.Log
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.PeripheralLightArrayPort
import kotlin.math.roundToInt

/**
 * Hardware bridge adapter implementing [PeripheralLightArrayPort] for external BLE / USB-Serial
 * 5x3 low-vision LED array visors.
 *
 * Encodes each [LightPerceptionGrid] into a compact 17-byte binary frame:
 * - Byte 0: Sync header `0xA5`
 * - Bytes 1..15: Row-major 15 sector bytes (`bit7` = 3Hz slow pulse flag, `bits6..0` = PWM brightness `0..100`)
 * - Byte 16: XOR checksum of bytes `1..15`
 *
 * Logs state transitions for hardware verification and retains [latestPacket] for BLE GATT / USB CDC transport.
 */
class PeripheralLedArrayTelemetryAdapter : PeripheralLightArrayPort {

    companion object {
        private const val TAG = "BlindAssistLedArray"
        private const val HEADER_BYTE: Byte = 0xA5.toByte()
    }

    @Volatile
    var latestPacket: ByteArray? = null
        private set

    private var lastSignature: Int = 0

    override fun pushGrid(grid: LightPerceptionGrid) {
        val packet = encodePacket(grid)
        latestPacket = packet
        val sig = packet.contentHashCode()
        if (sig != lastSignature) {
            lastSignature = sig
            val activeSummary = grid.cells
                .filter { it.luminance > 0f }
                .joinToString(",") { c ->
                    val pulseTag = if (c.pulseSlow3Hz) "@3Hz" else ""
                    "r${c.row}c${c.col}:${(c.luminance * 100).roundToInt()}%$pulseTag"
                }
                .ifEmpty { "all-dark" }
            Log.i(TAG, "[LED_ARRAY_5x3] active=[$activeSummary] packetBytes=${packet.size}")
        }
    }

    override fun clear() {
        if (latestPacket != null || lastSignature != 0) {
            latestPacket = null
            lastSignature = 0
            Log.i(TAG, "[LED_ARRAY_5x3] cleared (all sectors off)")
        }
    }

    fun encodePacket(grid: LightPerceptionGrid): ByteArray {
        val packet = ByteArray(17)
        packet[0] = HEADER_BYTE
        var xor = 0
        for (row in 0 until 3) {
            for (col in 0 until 5) {
                val cell = grid.cellAt(col, row)
                val pwm = ((cell?.luminance ?: 0f).coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)
                val pulseBit = if (cell?.pulseSlow3Hz == true) 0x80 else 0x00
                val encoded = (pulseBit or pwm) and 0xFF
                val idx = 1 + row * 5 + col
                packet[idx] = encoded.toByte()
                xor = xor xor encoded
            }
        }
        packet[16] = (xor and 0xFF).toByte()
        return packet
    }
}
