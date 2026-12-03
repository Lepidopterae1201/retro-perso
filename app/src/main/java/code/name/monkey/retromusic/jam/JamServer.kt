package code.name.monkey.retromusic.jam

import fi.iki.elonen.NanoHTTPD
import java.net.InetAddress
import org.json.JSONArray
import org.json.JSONObject

/** Serves the guest page and its small JSON API. */
class JamServer(
    port: Int,
    private val session: JamSession,
    private val page: String,
) : NanoHTTPD(port) {

    override fun serve(request: IHTTPSession): Response {
        val remote = runCatching { InetAddress.getByName(request.remoteIpAddress) }.getOrNull()
        if (remote == null || !JamNetwork.isLocal(remote)) return error(Response.Status.FORBIDDEN)
        if (request.method == Method.GET && request.uri == "/") {
            return respond(Response.Status.OK, "text/html", page)
        }
        if (request.method == Method.POST) {
            // Only small forms are accepted: refuse anything big before reading it.
            val length = request.headers["content-length"]?.toLongOrNull() ?: 0
            if (length > MAX_FORM) return error(Response.Status.BAD_REQUEST)
            runCatching { request.parseBody(HashMap()) }
                .onFailure { return error(Response.Status.BAD_REQUEST) }
        }
        val params = request.parameters.mapValues { it.value.firstOrNull().orEmpty() }
        if (!params["code"].equals(session.code, ignoreCase = true)) {
            return error(Response.Status.FORBIDDEN)
        }
        return when {
            request.method == Method.POST && request.uri == "/api/join" -> {
                val token = session.join(params["name"].orEmpty())
                    ?: return error(Response.Status.BAD_REQUEST)
                json(JSONObject().put("token", token))
            }

            request.method == Method.GET && request.uri == "/api/state" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                json(state(name))
            }

            else -> error(Response.Status.NOT_FOUND)
        }
    }

    private fun state(guest: String): JSONObject {
        val tracks = JSONArray()
        session.tracks.forEach {
            tracks.put(
                JSONObject()
                    .put("title", it.title)
                    .put("artist", it.artist)
                    .put("duration", it.duration)
                    .put("by", it.addedBy)
                    .put("current", it.id == session.currentId)
            )
        }
        return JSONObject()
            .put("host", session.hostName)
            .put("you", guest)
            .put("playing", session.playing)
            .put("guests", JSONArray(session.guests))
            .put("tracks", tracks)
    }

    private fun json(body: JSONObject) =
        respond(Response.Status.OK, "application/json", body.toString())

    private fun error(status: Response.Status) = respond(status, "text/plain", status.description)

    private fun respond(status: Response.Status, mime: String, body: String): Response =
        newFixedLengthResponse(status, "$mime; charset=utf-8", body).apply {
            addHeader("Cache-Control", "no-store")
            // An unread request body would corrupt the next request on a kept-alive connection.
            closeConnection(true)
        }

    private companion object {
        const val MAX_FORM = 4096L
    }
}
