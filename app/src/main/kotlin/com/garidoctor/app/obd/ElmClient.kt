package com.garidoctor.app.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.garidoctor.core.obd.DiagnosticTroubleCode
import com.garidoctor.core.obd.DtcInfo
import com.garidoctor.core.obd.LiveData
import com.garidoctor.core.obd.MonitorStatus
import com.garidoctor.core.obd.ObdDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.util.UUID

/**
 * A byte pipe to an ELM327 adapter. Bluetooth (SPP socket) and USB (serial cable via OTG) both
 * implement it, so the ELM327 conversation in [ElmClient] is written once.
 */
interface ElmLink : Closeable {
    fun write(bytes: ByteArray)
    /** Reads what has arrived, waiting at most [timeoutMs]. Returns 0 when nothing came. */
    fun read(buffer: ByteArray, timeoutMs: Int): Int
}

private class BluetoothLink(private val socket: BluetoothSocket) : ElmLink {
    override fun write(bytes: ByteArray) { socket.outputStream.write(bytes); socket.outputStream.flush() }
    override fun read(buffer: ByteArray, timeoutMs: Int): Int {
        // available() instead of a blocking read, so a silent dongle can't hang the coroutine.
        val n = socket.inputStream.available()
        return if (n > 0) socket.inputStream.read(buffer, 0, minOf(n, buffer.size)) else 0
    }
    override fun close() = socket.close()
}

/** What the car told us right after connecting. Any field may be missing on older cars. */
data class CarInfo(
    val protocol: String?,
    val adapterVolts: Double?,
    val status: MonitorStatus?,
    val supportedPids: Set<Int>,
    val vin: String?,
    /** False when the adapter works but the car's engine computer never answered any protocol. */
    val carResponding: Boolean = true,
)

/** The adapter is fine but the car didn't answer (ignition off, or not an OBD-II car). */
class CarNotRespondingException(raw: String) : Exception("The car isn't responding ($raw)")

/** The link to the adapter itself is gone (unplugged, out of range, Bluetooth turned off). */
class AdapterLostException(cause: Throwable?) : java.io.IOException("Lost the connection to the adapter", cause)

/** The car refused to clear codes (usually: engine running, or ignition off). */
class ClearRefusedException(raw: String) : Exception("The car didn't confirm the clear ($raw)")

/**
 * ELM327 client over Bluetooth Classic, Bluetooth LE, Wi-Fi or USB. All parsing lives in [ObdDecoder] (:core).
 * Bluetooth callers must hold BLUETOOTH_CONNECT (API 31+); USB callers need the device permission
 * from [UsbElm.requestPermission].
 */
@SuppressLint("MissingPermission")
class ElmClient(private val context: Context) : Closeable {
    private var link: ElmLink? = null
    /** An ELM327 handles one command at a time; live data and a code read must take turns. */
    private val lock = Mutex()
    val isConnected: Boolean get() = link != null
    /** An ELM327 always ends with ">", even for "NO DATA"; several silent timeouts in a row mean it's gone. */
    private var silentTimeouts = 0

    private val adapter: BluetoothAdapter? get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    fun bondedDevices(): List<BluetoothDevice> = adapter?.bondedDevices?.toList().orEmpty()
        .sortedByDescending { (it.name ?: "").contains("OBD", true) || (it.name ?: "").contains("ELM", true) || (it.name ?: "").contains("V-LINK", true) }

    val isEnabled: Boolean get() = adapter?.isEnabled == true

    suspend fun connect(device: BluetoothDevice) = withContext(Dispatchers.IO) {
        close()
        // Stopping discovery only speeds up the connect; on Android 12+ it needs BLUETOOTH_SCAN,
        // which a paired-classic connect doesn't otherwise need, so skip it without that permission.
        if (Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
            runCatching { adapter?.cancelDiscovery() }
        }
        link = BluetoothLink(openRfcomm(device))
        initialise()
    }

    /**
     * Cheap ELM327 clones often refuse the standard secure SPP socket. Try, in order: secure SPP,
     * insecure SPP, then raw RFCOMM channel 1 (what most clones actually listen on).
     */
    private fun openRfcomm(device: BluetoothDevice): BluetoothSocket {
        val attempts: List<() -> BluetoothSocket> = listOf(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            { device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket },
        )
        var last: Throwable? = null
        for (make in attempts) {
            val s = runCatching(make).getOrElse { last = it; null } ?: continue
            try { s.connect(); return s } catch (e: Exception) { last = e; runCatching { s.close() } }
        }
        throw java.io.IOException("Couldn't open the adapter's Bluetooth link: ${last?.message}", last)
    }

    /** Opens a USB cable, finding its baud rate (38400 is the ELM327 default; clones vary). */
    suspend fun connect(usb: UsbElm.Adapter) = withContext(Dispatchers.IO) {
        close()
        var lastError: Throwable? = null
        for (baud in UsbElm.BAUD_RATES) {
            val l = runCatching { UsbElm.open(context, usb, baud) }.getOrElse { lastError = it; null } ?: continue
            link = l
            val reply = runCatching { send("ATZ", 2500) }.getOrDefault("")
            if (reply.contains("ELM", ignoreCase = true)) { initialise(); return@withContext }
            close()
        }
        throw lastError ?: IllegalStateException("No reply from the adapter. Turn the ignition ON and try again.")
    }

    suspend fun connectWifi(host: String, port: Int) = withContext(Dispatchers.IO) {
        close()
        link = WifiElm.open(context, host, port)
        initialise()
    }

    suspend fun connectBle(device: BluetoothDevice) = withContext(Dispatchers.IO) {
        close()
        link = BleElm.open(context, device)
        initialise()
    }

    /** Cheap clones take a second or two to reset, so ATZ gets a longer wait than the rest. */
    private suspend fun initialise() = ObdDecoder.INIT_COMMANDS.forEach { send(it, if (it == "ATZ") 5000 else 3000) }

    private var supported: Set<Int> = emptySet()

    /** Like runCatching for a probe step, but a lost adapter or a cancelled screen still stops everything. */
    private inline fun <T> soft(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: AdapterLostException) { throw e
    } catch (e: TimeoutCancellationException) { Result.failure(e)
    } catch (e: kotlinx.coroutines.CancellationException) { throw e
    } catch (e: Exception) { Result.failure(e) }

    /**
     * Asks the car what it supports, once per connection. The first 0100 makes the adapter search
     * for the car's protocol, which can take several seconds on older (K-line) cars.
     */
    suspend fun probe(): CarInfo {
        val volts = soft { ObdDecoder.decodeAdapterVoltage(send("ATRV", 2000)) }.getOrNull()
        var first = soft { send("0100", 12_000) }.getOrDefault("")
        // Auto-search can miss older K-line cars; ask each protocol by name before giving up.
        // Order: K-line (ISO 9141, KWP slow/fast) first, as those are what older Asian cars use.
        if (ObdDecoder.decodeSupported(first).isEmpty() && ObdDecoder.carNotResponding(first)) {
            for (p in listOf("3", "4", "5", "6", "7", "8", "9", "1", "2")) {
                soft { send("ATSP$p", 2000) }
                val r = soft { send("0100", 9000) }.getOrDefault("")
                if (ObdDecoder.decodeSupported(r).isNotEmpty()) { first = r; break }
            }
            if (ObdDecoder.decodeSupported(first).isEmpty()) first = extendedKLine() ?: first
            if (ObdDecoder.decodeSupported(first).isEmpty()) soft { send("ATD", 2000); initialise() } // back to defaults for the next try
        }
        val sup = HashSet<Int>(ObdDecoder.decodeSupported(first))
        if (0x20 in sup) for ((i, cmd) in listOf("0120", "0140").withIndex()) {
            val got = ObdDecoder.decodeSupported(soft { send(cmd, 3000) }.getOrNull() ?: break)
            if (got.isEmpty()) break
            sup += got
            if ((i + 2) * 0x20 !in got) break // the next block's "supported" bit
        }
        supported = sup
        if (sup.isEmpty() && ObdDecoder.carNotResponding(first)) return CarInfo(null, volts, null, sup, null, carResponding = false)
        val protocol = soft { ObdDecoder.protocolName(send("ATDP", 2000)) }.getOrNull()
        val status = if (sup.isEmpty() || 0x01 in sup) soft { ObdDecoder.decodeStatus(send("0101", 3000)) }.getOrNull() else null
        val vin = soft { ObdDecoder.decodeVin(send("0902", 6000)) }.getOrNull()
        return CarInfo(protocol, volts, status, sup, vin)
    }

    /**
     * Last resort for older Toyota/Daihatsu ECUs (e.g. 2004–2011 Avanza/Xenia) that ignore the
     * standard OBD-II wake-up: K-line with the engine ECU's own address (0x10/0x11), the slow
     * init sent to that address, and 9600 baud. Returns the first real mode-01 reply, or null.
     * Every reply is logged in debug builds, so a car that answers only manufacturer services
     * (10 81 / 21 01) still shows up in the log.
     */
    private suspend fun extendedKLine(): String? {
        val variants: List<List<String>> = listOf(
            listOf("ATSP5", "ATSH8110F1"), listOf("ATSP5", "ATSH8111F1"), listOf("ATSP5", "ATSH8112F1"),
            listOf("ATSP4", "ATSH8110F1"), listOf("ATSP4", "ATIIA10", "ATSH8110F1"),
            listOf("ATSP3", "ATIIA10"), listOf("ATSP3", "ATIIA11"), listOf("ATSP3", "ATIB96"), listOf("ATSP4", "ATIB96"),
        )
        for (v in variants) {
            soft { send("ATD", 2000); send("ATE0", 1500); send("ATS0", 1500); send("ATH1", 1500) }
            v.forEach { soft { send(it, 2000) } }
            val r = soft { send("0100", 8000) }.getOrDefault("")
            if (ObdDecoder.decodeSupported(r).isNotEmpty()) { soft { send("ATH0", 1500) }; return r }
            if (!ObdDecoder.carNotResponding(r)) continue
            // Mode 01 refused: does the ECU answer manufacturer diagnostics at all? (logged only)
            listOf("1081", "2101").forEach { cmd -> soft { send(cmd, 5000) } }
        }
        return null
    }

    suspend fun adapterVolts(): Double? =
        try { ObdDecoder.decodeAdapterVoltage(send("ATRV", 2000)) } catch (e: TimeoutCancellationException) { null }

    suspend fun send(cmd: String, timeoutMs: Long = 4000): String = lock.withLock { withContext(Dispatchers.IO) {
        val l = link ?: throw AdapterLostException(null)
        val buf = ByteArray(1024) // usb-serial needs at least one max-size USB packet (512 on high-speed chips)
        try {
            // Drop anything left from a command that timed out, so it isn't read as this reply.
            var guard = 0
            while (guard++ < 20 && l.read(buf, 5) > 0) Unit // 5 ms: 0 means "block forever" on USB
            withTimeout(timeoutMs) {
                l.write("$cmd\r".toByteArray())
                val sb = StringBuilder()
                var done = false
                while (isActive && !done) {
                    val n = l.read(buf, 50)
                    if (n < 0) throw AdapterLostException(null)
                    if (n == 0) { delay(10); continue }
                    for (i in 0 until n) {
                        val c = (buf[i].toInt() and 0xFF).toChar()
                        if (c == '>') { done = true; break }
                        sb.append(c)
                    }
                }
                sb.toString().trim()
            }.also { silentTimeouts = 0 }
        } catch (e: TimeoutCancellationException) {
            if (++silentTimeouts >= 4) { silentTimeouts = 0; throw AdapterLostException(e) }
            throw e
        } catch (e: java.io.IOException) {
            if (e is AdapterLostException) throw e
            throw AdapterLostException(e)
        }.also { if (com.garidoctor.app.BuildConfig.DEBUG) android.util.Log.d("ELM", "$cmd -> ${it.replace("\r", " | ")}") }
    } }

    /** Sends [cmd]; throws [CarNotRespondingException] if the adapter says the car didn't answer. */
    private suspend fun ask(cmd: String, timeoutMs: Long): String =
        send(cmd, timeoutMs).also { if (ObdDecoder.carNotResponding(it)) throw CarNotRespondingException(it) }

    suspend fun readCodes(dict: Map<String, DtcInfo>): List<DiagnosticTroubleCode> = ObdDecoder.decodeDtcs(ask("03", 8000), dict)
    /** Faults seen once but not yet confirmed; they often explain a problem before the light comes on. */
    suspend fun readPending(dict: Map<String, DtcInfo>): List<DiagnosticTroubleCode> =
        soft { ObdDecoder.decodeDtcs(ask("07", 8000), dict, responseByte = 0x47) }.getOrDefault(emptyList())
    /** Clears stored codes and the check-engine light. Throws unless the car confirms with "44". */
    suspend fun clearCodes() {
        val r = ask("04", 8000)
        if (!ObdDecoder.clearConfirmed(r)) throw ClearRefusedException(r)
    }

    /**
     * One pass of live data. [full] = every supported reading; otherwise only the fast-changing ones
     * (RPM, speed, load…), so gauges refresh about once a second even on slow K-line cars.
     * A reading the car skips is left out; a lost adapter throws [AdapterLostException].
     */
    suspend fun readLive(full: Boolean = true): List<LiveData> =
        ObdDecoder.livePidsFor(supported).filter { full || it in ObdDecoder.FAST_PIDS }.mapNotNull { pid ->
            try { ObdDecoder.decodeLive(send(pid, 2000)) } catch (e: TimeoutCancellationException) { null }
        }

    override fun close() { runCatching { link?.close() }; link = null; supported = emptySet(); silentTimeouts = 0 }

    companion object { val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB") }
}
