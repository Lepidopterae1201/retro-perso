package code.name.monkey.retromusic.jam

import fi.iki.elonen.NanoHTTPD
import java.net.InetAddress
import java.net.URLEncoder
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
        if (remote == null || !JamNetwork.isAllowed(remote, session.remote)) return error(Response.Status.FORBIDDEN)
        if (request.method == Method.GET && request.uri == "/") {
            return respond(Response.Status.OK, "text/html", page)
        }
        if (request.method == Method.GET && request.uri in MEDIA) return media(request)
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
                session.votes.onPlaying(session.playing)
                val action = when (request.uri) {
                    "/api/skip" -> session.votes.requestSkip(name, id)
                    "/api/previous" -> session.votes.requestPrevious(name, id)
                    "/api/pause" -> session.votes.requestPlaying(name, params["play"] == "true")
                    else -> session.votes.requestSong(name, id)
                }
                action?.let(session.perform)
                json(state(name).put("accepted", action != null))
            }

            request.method == Method.GET && request.uri == "/api/state" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                session.votes.saw(name)
                json(state(name, params["since"]?.toLongOrNull()))
            }

            request.method == Method.POST && request.uri == "/api/pick" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                result(pick(name, params["id"]?.toLongOrNull()))
            }

            request.method == Method.POST && request.uri == "/api/say" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                json(JSONObject().put("sent", session.chat.say(name, params["text"].orEmpty())))
            }

            request.method == Method.POST && request.uri == "/api/share" -> {
                val name = session.guestName(params["token"].orEmpty())
                    ?: return error(Response.Status.UNAUTHORIZED)
                if (params["allow"] == "false") {
                    session.keptPrivate.add(name)
                } else {
                    session.keptPrivate.remove(name)
                }
                json(state(name))
            }

            else -> error(Response.Status.NOT_FOUND)
        }
    }

    /** Audio goes to the page's player or to a download, so the token travels in the address. */
    private fun media(request: IHTTPSession): Response {
        val params = request.parameters.mapValues { it.value.firstOrNull().orEmpty() }
        if (!params["code"].equals(session.code, ignoreCase = true)) {
            return error(Response.Status.FORBIDDEN)
        }
        val guest = session.guestName(params["token"].orEmpty())
            ?: return error(Response.Status.UNAUTHORIZED)
        if (request.uri == "/api/zip") return zip(guest)
        if (request.uri == "/api/queue") return json(queue())
        if (request.uri == "/api/catalogue") return json(catalogue())
        if (request.uri == "/api/qr") return qr(request.headers["host"].orEmpty())
        val id = params["id"]?.toLongOrNull() ?: return error(Response.Status.BAD_REQUEST)
        if (request.uri == "/api/cover") return cover(id)
        if (request.uri == "/api/lyrics") {
            if (session.tracks.none { it.id == id }) return error(Response.Status.NOT_FOUND)
            return json(JSONObject().put("text", session.lyrics(id).orEmpty().take(MAX_LYRICS)))
        }
        val all = session.tracks
        val current = all.getOrNull(session.currentIndex)?.id
        val allowed = if (request.uri == "/api/audio") {
            // Listening only gives what is playing now.
            session.listening && id == current
        } else {
            session.mayDownload(id, guest) && all.any { it.id == id }
        }
        if (!allowed) return error(Response.Status.FORBIDDEN)
        val audio = session.audio(id) ?: return error(Response.Status.NOT_FOUND)
        return runCatching {
            if (request.uri == "/api/audio") {
                stream(audio, request.headers["range"])
            } else {
                newFixedLengthResponse(Response.Status.OK, audio.mime, audio.open(), audio.length)
                    .attachment(audio.fileName)
            }
        }.getOrElse { error(Response.Status.INTERNAL_ERROR) }
    }

    private fun stream(audio: JamAudio, header: String?): Response {
        if (header == null) {
            return newFixedLengthResponse(
                Response.Status.OK, audio.mime, audio.open(), audio.length
            ).apply { addHeader("Accept-Ranges", "bytes") }
        }
        val range = JamAudio.range(header, audio.length)
            ?: return error(Response.Status.RANGE_NOT_SATISFIABLE)
        return newFixedLengthResponse(
            Response.Status.PARTIAL_CONTENT, audio.mime,
            audio.open(range.first), range.last - range.first + 1
        ).apply {
            addHeader("Accept-Ranges", "bytes")
            addHeader("Content-Range", "bytes ${range.first}-${range.last}/${audio.length}")
        }
    }

    private fun zip(guest: String): Response {
        val songs = session.tracks.map { it.id }.distinct()
            .filter { session.mayDownload(it, guest) }
            .take(MAX_ZIP)
            .mapNotNull { session.audio(it) }
        if (songs.isEmpty()) return error(Response.Status.FORBIDDEN)
        return newChunkedResponse(Response.Status.OK, "application/zip", JamAudio.zip(songs))
            .attachment("jam.zip")
    }

    private fun Response.attachment(name: String) = apply {
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        addHeader("Content-Disposition", "attachment; filename*=UTF-8''$encoded")
    }

    private fun pick(guest: String, id: Long?): String {
        if (session.catalogue.tracks.none { it.id == id } || id == null) return "FAILED"
        if (session.tracks.any { it.id == id } || !session.picking.add(id)) return "ALREADY"
        if (!session.reserveUpload(guest)) {
            session.picking.remove(id)
            return "LIMIT"
        }
        session.pick(id, guest)
        return "ADDED"
    }

    private fun catalogue(): JSONObject {
        val catalogue = session.catalogue
        return JSONObject()
            .put("version", catalogue.version)
            .put("tracks", list(catalogue.tracks))
    }

    /** The invitation as a picture, for the big screen; [host] is the address the page used. */
    private fun qr(host: String): Response {
        if (!host.matches(ADDRESS)) return error(Response.Status.BAD_REQUEST)
        val svg = JamQr.svg("http://$host/?code=${session.code}")
        return respond(Response.Status.OK, "image/svg+xml", svg)
    }

    /** The whole playlist, fetched by a page when its version changes. */
    private fun queue(): JSONObject {
        // Read the version first: a change in between is then fetched again.
        val version = session.queueVersion
        return JSONObject().put("version", version).put("tracks", list(session.tracks))
    }

    private fun list(songs: List<JamTrack>): JSONArray {
        val tracks = JSONArray()
        songs.take(MAX_QUEUE).forEach {
            tracks.put(
                JSONObject()
                    // As text: ids do not fit in every JavaScript number.
                    .put("id", it.id.toString())
                    .put("title", it.title)
                    .put("artist", it.artist)
                    .put("duration", it.duration)
                    .put("by", it.addedBy)
            )
        }
        return tracks
    }

    private fun cover(id: Long): Response {
        if (session.tracks.none { it.id == id } && session.catalogue.tracks.none { it.id == id }) {
            return error(Response.Status.NOT_FOUND)
        }
        val image = session.cover(id) ?: return error(Response.Status.NOT_FOUND)
        return newFixedLengthResponse(
            Response.Status.OK, "image/jpeg", image.inputStream(), image.size.toLong()
        ).apply { addHeader("Cache-Control", "private, max-age=86400") }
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

    /** [since] is the last message the page has; null when it asks for none. */
    private fun state(guest: String, since: Long? = null): JSONObject {
        val all = session.tracks
        val current = session.currentIndex
        val votes = session.votes
        votes.onCurrentSong(all.getOrNull(current)?.id)
        // Only the songs someone voted for.
        val voted = JSONObject()
        votes.chosen().forEach {
            voted.put(
                it.toString(),
                JSONObject()
                    .put("votes", votes.nextVotes(it))
                    .put("voted", votes.hasVotedNext(guest, it))
            )
        }
        votes.onPlaying(session.playing)
        val messages = JSONArray()
        since?.let { session.chat.since(it) }?.forEach {
            messages.put(
                JSONObject()
                    .put("number", it.number)
                    .put("name", it.name)
                    .put("text", it.text)
                    .put("reaction", it.reaction)
            )
        }
        // Where the song is now, not when it was last read.
        val position = session.position +
            if (session.playing) System.currentTimeMillis() - session.positionAt else 0
        return JSONObject()
            .put("host", session.hostName)
            .put("you", guest)
            .put("playing", session.playing)
            .put("listening", session.listening)
            .put("downloads", session.downloads)
            .put("share", guest !in session.keptPrivate)
            .put("currentId", all.getOrNull(current)?.id?.toString().orEmpty())
            .put("position", position)
            .put("messages", messages)
            .put("control", votes.control.name)
            .put("needed", votes.needed())
            .put("skipVotes", votes.skipVotes())
            .put("skipVoted", votes.hasVotedSkip(guest))
            .put("previousVotes", votes.previousVotes())
            .put("previousVoted", votes.hasVotedPrevious(guest))
            .put("pauseVotes", votes.toggleVotes())
            .put("pauseVoted", votes.hasVotedToggle(guest))
            .put("guests", JSONArray(session.guests))
            .put("version", session.queueVersion)
            .put("currentIndex", current)
            .put("voted", voted)
            .put("promoted", JSONArray(session.promoted.map { it.toString() }))
            .put("catalogueName", session.catalogue.name)
            .put("catalogueVersion", session.catalogue.version)
            .put("private", JSONArray(session.keptPrivate.toList()))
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
        val CONTROLS = setOf("/api/skip", "/api/choose", "/api/previous", "/api/pause")
        val MEDIA = setOf("/api/audio", "/api/download", "/api/zip", "/api/cover", "/api/queue", "/api/catalogue", "/api/qr", "/api/lyrics")
        const val MAX_LYRICS = 20_000
        val ADDRESS = Regex("[0-9.]{7,15}(:[0-9]{1,5})?|localhost(:[0-9]{1,5})?")
        const val MAX_ZIP = 200
        const val MAX_QUEUE = 5000
    }
}
