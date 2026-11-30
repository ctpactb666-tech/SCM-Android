package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray?.objects(): List<JSONObject> =
    (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }

/** Bounds the number of composed cards inside the existing scrollable screen. */
@Composable
internal fun ScmPagedRows(rows: List<JSONObject>, resetKey: String, busy: Boolean,
                          empty: String, content: @Composable (JSONObject) -> Unit) {
    var requested by remember(resetKey) { mutableIntStateOf(0) }
    val window = listWindow(rows.size, requested)
    // If a deletion reduces the page count, keep the state clamped as well.
    SideEffect { if (requested != window.page) requested = window.page }
    if (rows.isEmpty()) {
        Text(empty, style = MaterialTheme.typography.bodySmall)
        return
    }
    Text("${window.from + 1}–${window.until} из ${rows.size}", style = MaterialTheme.typography.labelMedium)
    if (window.pages > 1) ScmPageControls(window.page, window.pages, busy) { requested = it }
    for (i in window.from until window.until) key(i, rows[i]) { content(rows[i]) }
    if (window.pages > 1) ScmPageControls(window.page, window.pages, busy) { requested = it }
}

@Composable
internal fun ScmPageControls(page: Int, pages: Int, busy: Boolean, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = !busy && page > 0, onClick = { onPage(page - 1) }) { Text("Назад") }
        Text("${page + 1}/$pages", style = MaterialTheme.typography.labelLarge)
        TextButton(enabled = !busy && page + 1 < pages, onClick = { onPage(page + 1) }) { Text("Далее") }
    }
}
