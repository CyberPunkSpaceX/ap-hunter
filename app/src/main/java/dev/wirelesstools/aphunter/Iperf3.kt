package dev.wirelesstools.aphunter

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * Minimal iPerf3 TCP client (single stream) speaking the iperf3 control protocol, so it works
 * against any stock `iperf3 -s` server. Upload = phone sends; reverse = server sends (download).
 */
class Iperf3(private val host: String, private val port: Int = 5201, private val seconds: Int = 10) {
    class Result(val mbps: Double, val bytes: Long, val seconds: Double, val serverMbps: Double?, val retransmits: Long?)

    @Volatile var cancelled = false

    private object S {
        const val TEST_START = 1; const val TEST_RUNNING = 2; const val TEST_END = 4
        const val PARAM_EXCHANGE = 9; const val CREATE_STREAMS = 10; const val SERVER_TERMINATE = 11
        const val EXCHANGE_RESULTS = 13; const val DISPLAY_RESULTS = 14; const val IPERF_START = 15; const val IPERF_DONE = 16
        const val ACCESS_DENIED = -1; const val SERVER_ERROR = -2
    }

    private fun cookie(): ByteArray {
        val chars = "abcdefghijklmnopqrstuvwxyz234567"
        val r = SecureRandom()
        val b = ByteArray(37)
        for (i in 0 until 36) b[i] = chars[r.nextInt(chars.length)].code.toByte()
        b[36] = 0
        return b
    }

    private fun writeJson(out: DataOutputStream, o: JSONObject) {
        val b = o.toString().toByteArray()
        out.writeInt(b.size); out.write(b); out.flush()
    }

    private fun readJson(inp: DataInputStream): JSONObject {
        val n = inp.readInt()
        if (n <= 0 || n > 1_000_000) throw IllegalStateException("bad JSON length $n")
        val b = ByteArray(n); inp.readFully(b)
        return JSONObject(String(b))
    }

    /** [progress] gets (elapsed seconds, Mbps over the last interval). */
    fun run(reverse: Boolean, progress: (Double, Double) -> Unit): Result {
        val ck = cookie()
        val ctrl = Socket()
        ctrl.connect(InetSocketAddress(host, port), 5000)
        ctrl.soTimeout = (seconds + 20) * 1000
        ctrl.tcpNoDelay = true
        val cin = DataInputStream(ctrl.getInputStream())
        val cout = DataOutputStream(ctrl.getOutputStream())
        var data: Socket? = null
        var myBytes = 0L
        var elapsed = 0.0
        var serverBytes: Long? = null
        var serverRetx: Long? = null
        try {
            cout.write(ck); cout.flush()
            loop@ while (true) {
                val state = cin.readByte().toInt()
                when (state) {
                    S.PARAM_EXCHANGE -> {
                        val p = JSONObject().put("tcp", true).put("omit", 0).put("time", seconds).put("num", 0)
                            .put("blockcount", 0).put("parallel", 1).put("len", 131072).put("pacing_timer", 1000)
                            .put("client_version", "3.16")
                        if (reverse) p.put("reverse", true)
                        writeJson(cout, p)
                    }
                    S.CREATE_STREAMS -> {
                        val d = Socket()
                        d.connect(InetSocketAddress(host, port), 5000)
                        d.soTimeout = 3000
                        d.getOutputStream().write(ck); d.getOutputStream().flush()
                        data = d
                    }
                    S.TEST_START -> {}
                    S.TEST_RUNNING -> {
                        val d = data ?: throw IllegalStateException("no data stream")
                        val t0 = System.nanoTime()
                        val end = t0 + seconds * 1_000_000_000L
                        var lastT = t0; var lastB = 0L
                        val buf = ByteArray(131072)
                        if (!reverse) SecureRandom().nextBytes(buf)
                        val dout = d.getOutputStream(); val din = d.getInputStream()
                        while (!cancelled) {
                            val now = System.nanoTime()
                            if (now >= end) break
                            if (reverse) {
                                val n = try { din.read(buf) } catch (e: java.net.SocketTimeoutException) { 0 }
                                if (n < 0) break
                                myBytes += n
                            } else { dout.write(buf); myBytes += buf.size }
                            if (now - lastT >= 1_000_000_000L) {
                                progress((now - t0) / 1e9, (myBytes - lastB) * 8 / ((now - lastT) / 1e9) / 1e6)
                                lastT = now; lastB = myBytes
                            }
                        }
                        elapsed = (System.nanoTime() - t0) / 1e9
                        cout.writeByte(S.TEST_END); cout.flush()
                        if (reverse) {
                            // drain whatever is still in flight so the server can finish cleanly
                            d.soTimeout = 300
                            try { while (din.read(buf) > 0) {} } catch (_: Exception) {}
                        }
                    }
                    S.EXCHANGE_RESULTS -> {
                        val stream = JSONObject().put("id", 1).put("bytes", myBytes).put("retransmits", -1).put("jitter", 0)
                            .put("errors", 0).put("omitted_errors", 0).put("packets", 0).put("omitted_packets", 0)
                            .put("start_time", 0).put("end_time", elapsed)
                        writeJson(cout, JSONObject().put("cpu_util_total", 0).put("cpu_util_user", 0).put("cpu_util_system", 0)
                            .put("sender_has_retransmits", if (reverse) 0 else -1).put("congestion_used", "unknown")
                            .put("streams", JSONArray().put(stream)))
                        val sr = readJson(cin)
                        val ss = sr.optJSONArray("streams")
                        if (ss != null && ss.length() > 0) {
                            serverBytes = ss.getJSONObject(0).optLong("bytes")
                            val rt = ss.getJSONObject(0).optLong("retransmits", -1)
                            if (rt >= 0 && reverse) serverRetx = rt
                        }
                    }
                    S.DISPLAY_RESULTS -> { cout.writeByte(S.IPERF_DONE); cout.flush(); break@loop }
                    S.IPERF_START, S.IPERF_DONE -> {}
                    S.SERVER_TERMINATE -> throw IllegalStateException("server terminated the test")
                    S.ACCESS_DENIED -> throw IllegalStateException("server is busy with another test (access denied)")
                    S.SERVER_ERROR -> {
                        val ie = try { cin.readInt() } catch (e: Exception) { 0 }
                        throw IllegalStateException("server error (iperf errno $ie)")
                    }
                    else -> {}
                }
                if (cancelled) throw InterruptedException("cancelled")
            }
        } finally {
            try { data?.close() } catch (_: Exception) {}
            try { ctrl.close() } catch (_: Exception) {}
        }
        val secs = if (elapsed > 0) elapsed else seconds.toDouble()
        val sb = serverBytes
        // what actually arrived is what counts: server's count for upload, ours for download
        val counted = if (!reverse && sb != null && sb > 0) sb else myBytes
        return Result(counted * 8 / secs / 1e6, counted, secs, sb?.let { it * 8 / secs / 1e6 }, serverRetx)
    }
}
