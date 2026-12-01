package com.scm.party

import org.json.JSONArray
import org.json.JSONObject

/** Synthetic roster; never sent to any collection endpoint or persisted. */
internal object GoldOverlayDemo {
    const val ACTION = "com.scm.party.OVERLAY_DEMO"
    fun roster(): JSONObject {
        val people = JSONArray()
        repeat(12) { index ->
            val role = when (index % 3) { 0 -> "donat"; 1 -> "ruby"; else -> "guest" }
            val row = JSONObject().put("uid", (index + 1).toLong())
                .put("nick", "Тестовый игрок ${index + 1}")
                .put("tag", "SCM_TEST_${index + 1}")
                .put("role", role).put("done", false)
            if (role == "donat") row.put("tickets", index + 2)
            if (role == "ruby") row.put("diamonds", index + 3)
            people.put(row)
        }
        return JSONObject().put("slot", 1).put("round", "demo").put("participants", people)
    }
    fun mark(data: JSONObject, uid: Long, done: Boolean): Boolean {
        val row = data.rows("participants").firstOrNull { it.optLong("uid") == uid } ?: return false
        row.put("done", done)
        return true
    }
}
