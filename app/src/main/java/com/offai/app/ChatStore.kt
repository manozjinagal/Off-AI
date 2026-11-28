package com.offai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ChatSummary(
    val id: String,
    val title: String,
    val model: String?,
    val updated: Long,
    val count: Int,
)

data class SavedChat(val id: String, val model: String?, val messages: List<ChatMessage>)

/** Saves conversations as small JSON files in the app's private storage. */
class ChatStore(context: Context) {
    private val dir = File(context.filesDir, "chats").apply { mkdirs() }

    fun save(id: String, model: String?, messages: List<ChatMessage>) {
        if (messages.none { it.fromUser }) return
        val title = messages.first { it.fromUser }.text.lineSequence().first().take(60)
        val arr = JSONArray()
        messages.forEach { m ->
            val o = JSONObject().put("u", m.fromUser).put("t", m.text).put("e", m.isError)
            m.attachment?.let { a ->
                o.put("a", JSONObject().put("n", a.name).put("k", a.kind).put("i", a.info).put("x", a.text)
                    .put("p", a.memoryPercent).put("w", a.warning ?: ""))
            }
            arr.put(o)
        }
        val json = JSONObject()
            .put("id", id)
            .put("title", title)
            .put("model", model ?: JSONObject.NULL)
            .put("updated", System.currentTimeMillis())
            .put("messages", arr)
        val tmp = File(dir, "$id.json.tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(File(dir, "$id.json"))
    }

    fun load(id: String): SavedChat? = try {
        val json = JSONObject(File(dir, "$id.json").readText())
        val arr = json.getJSONArray("messages")
        val messages = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val a = o.optJSONObject("a")?.let { j ->
                Attachment(
                    name = j.optString("n", "File"),
                    kind = j.optString("k", "pdf"),
                    info = j.optString("i", ""),
                    text = j.optString("x", ""),
                    memoryPercent = j.optInt("p", 0),
                    warning = j.optString("w", "").ifBlank { null },
                )
            }
            ChatMessage(o.getBoolean("u"), o.getString("t"), o.optBoolean("e", false), a)
        }
        SavedChat(id, json.optString("model").takeIf { it.isNotBlank() && it != "null" }, messages)
    } catch (_: Exception) {
        null
    }

    fun list(): List<ChatSummary> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
            try {
                val json = JSONObject(f.readText())
                ChatSummary(
                    id = json.getString("id"),
                    title = json.optString("title", "Chat"),
                    model = json.optString("model").takeIf { it.isNotBlank() && it != "null" },
                    updated = json.optLong("updated", f.lastModified()),
                    count = json.getJSONArray("messages").length(),
                )
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.updated }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }
}
