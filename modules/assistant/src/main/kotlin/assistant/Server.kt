package assistant

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import genai.Json
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors

data class HttpReply(val status: Int, val body: String)

/**
 * The HTTP rules, separate from the socket code so they can be tested.
 *  - GET /health: no token, says nothing about the data.
 *  - POST /ask {"question": "..."}: needs "Authorization: Bearer <token>". Wrong or missing token gets 401 before anything else runs.
 *  - Bodies over 2 KB are refused, questions over 500 characters are refused, and at most [maxPerMinute] asks are served per minute in total.
 *  - Asks run one at a time (the spending cap is not built for concurrent writers).
 */
class AskService(
    private val assistant: BankingAssistant,
    token: String,
    private val maxPerMinute: Int = 20,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val tokenHash = sha(token)
    private var windowStart = 0L
    private var inWindow = 0
    private val lock = Any()

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    private fun err(status: Int, msg: String) = HttpReply(status, """{"error":${ClaudeHttp.q(msg)}}""")

    fun handle(method: String, path: String, authHeader: String?, body: String): HttpReply {
        if (path == "/health") return if (method == "GET") HttpReply(200, """{"status":"ok"}""") else err(405, "method not allowed")
        if (path != "/ask") return err(404, "not found")
        if (method != "POST") return err(405, "method not allowed")
        val given = authHeader?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()
        if (given == null || !MessageDigest.isEqual(sha(given), tokenHash)) return err(401, "unauthorized")
        if (body.length > 2048) return err(413, "request too large")
        val q = try { Json.parseObject(body)["question"] as? String } catch (e: Exception) { null }
        if (q.isNullOrBlank()) return err(400, "send JSON like {\"question\":\"...\"}")
        if (q.length > 500) return err(400, "question too long")
        synchronized(lock) {
            val now = clock()
            if (now - windowStart >= 60_000) { windowStart = now; inWindow = 0 }
            if (++inWindow > maxPerMinute) return err(429, "too many requests, try again in a minute")
            val r = assistant.handle(q)
            val trace = r.trace.joinToString(",") { """{"stage":${ClaudeHttp.q(it.stage)},"detail":${ClaudeHttp.q(it.detail)}}""" }
            return HttpReply(200, """{"answer":${ClaudeHttp.q(r.text)},"route":"${r.route}","trace":[$trace]}""")
        }
    }
}

fun serve(assistant: BankingAssistant, plannerName: String) {
    val token = System.getenv("APP_TOKEN")?.takeIf { it.length >= 16 }
        ?: run { System.err.println("Refusing to start: set APP_TOKEN to a secret of at least 16 characters."); kotlin.system.exitProcess(2) }
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val svc = AskService(assistant, token)
    val server = HttpServer.create(InetSocketAddress(port), 0)
    server.createContext("/") { ex: HttpExchange ->
        val reply = try {
            val body = ex.requestBody.readNBytes(2049).toString(Charsets.UTF_8)
            svc.handle(ex.requestMethod, ex.requestURI.path, ex.requestHeaders.getFirst("Authorization"), body)
        } catch (e: Exception) { e.printStackTrace(); HttpReply(500, """{"error":"internal error"}""") }
        val bytes = reply.body.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(reply.status, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
    server.executor = Executors.newFixedThreadPool(4)
    server.start()
    println("listening on :$port, planner: $plannerName")
}
