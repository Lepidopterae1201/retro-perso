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
    private val inbox: JamInbox,
) : NanoHTTPD(port) {

    override fun serve(request: IHTTPSession): Response {
        val remote = runCatching { InetAddress.getByName(request.remoteIpAddress) }.getOrNull()
        if (remote == null || !JamNetwork.isLocal(remote)) return error(Response.Status.FORBIDDEN)
        if (request.method == Method.GET && request.uri == "/") {
            return respond(Response.Status.OK, "text/html", page)
        }
        // A song is streamed to disk, not parsed as a form.
        if (request.method == Method.POST && request.uri == "/api/upload") return upload(request)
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

            request.method == Method.POST && request.uri in CONTROLS -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                val id = params["id"]?.toLongOrNull()
                    ?: return error(Response.Status.BAD_REQUEST)
                // Only songs of the Jam playlist can be asked for.
                if (session.tracks.none { it.id == id }) return json(state(name))
                val action = if (request.uri == "/api/skip") {
                    session.votes.requestSkip(name, id)
                } else {
                    session.votes.requestSong(name, id)
                }
                action?.let(session.perform)
                json(state(name))
            }

            request.method == Method.GET && request.uri == "/api/state" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                session.votes.saw(name)
                json(state(name))
            }

            else -> error(Response.Status.NOT_FOUND)
        }
    }

    private fun upload(request: IHTTPSession): Response {
        val params = request.parameters.mapValues { it.value.firstOrNull().orEmpty() }
        if (!params["code"].equals(session.code, ignoreCase = true)) {
            return error(Response.Status.FORBIDDEN)
        }
        val guest = session.guestName(params["token"].orEmpty())
            ?: return error(Response.Status.UNAUTHORIZED)
        val length = request.headers["content-length"]?.toLongOrNull() ?: 0
        if (!session.reserveUpload(guest)) return result("LIMIT")
        val outcome = inbox.receive(request.inputStream, length, params["name"].orEmpty(), guest)
        if (outcome != JamInbox.Result.ADDED) session.cancelUpload(guest)
        return result(outcome.name)
    }

    private fun result(name: String) = json(JSONObject().put("result", name))

    private fun state(guest: String): JSONObject {
        val tracks = JSONArray()
        val all = session.tracks
        val current = session.currentIndex
        val votes = session.votes
        votes.onCurrentSong(all.getOrNull(current)?.id)
        // The queue may be a whole library: send what surrounds the current song.
        val from = (current - BEFORE).coerceAtLeast(0)
        for (index in from until minOf(all.size, from + WINDOW)) {
            val track = all[index]
            tracks.put(
                JSONObject()
                    // As text: ids do not fit in every JavaScript number.
                    .put("id", track.id.toString())
                    .put("votes", votes.nextVotes(track.id))
                    .put("voted", votes.hasVotedNext(guest, track.id))
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("duration", track.duration)
                    .put("by", track.addedBy)
                    .put("current", index == current)
            )
        }
        return JSONObject()
            .put("host", session.hostName)
            .put("you", guest)
            .put("playing", session.playing)
            .put("control", votes.control.name)
            .put("needed", votes.needed())
            .put("skipVotes", votes.skipVotes())
            .put("skipVoted", votes.hasVotedSkip(guest))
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
        val CONTROLS = setOf("/api/skip", "/api/choose")
        const val BEFORE = 5
        const val WINDOW = 200
    }
}
