package com.scm.party

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

internal object ScmReactions {
    val quick = listOf("👍","❤️","😂","🔥","👑","👎")
    val extra = listOf("👏","😁","🤝","🥰","😍","😢","😡","🎉","😎","🤔","💯","🙏")
    val all = (quick + extra).toSet()
    fun toggle(current:String?, choice:String):String? {
        require(choice in all)
        return choice.takeUnless { it == current }
    }
}

internal fun JSONObject.hasMyReaction(emoji:String):Boolean {
    val mine = optJSONArray("my_reactions") ?: return false
    return (0 until mine.length()).any { mine.optString(it) == emoji }
}

@Composable
internal fun rememberQuickReaction(uid:Long):MutableState<String> {
    val ctx = LocalContext.current
    val prefs = remember(uid) { ctx.getSharedPreferences("scm_reaction_$uid", 0) }
    val choice = remember(prefs) { mutableStateOf(prefs.getString("quick",null)?.takeIf { it in ScmReactions.all } ?: "👍") }
    LaunchedEffect(prefs,choice.value) { prefs.edit().putString("quick",choice.value).apply() }
    return choice
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScmReactionPicker(enabled:Boolean, mine:(String)->Boolean, quick:MutableState<String>, react:(String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val motion = LocalScmMotion.current
    Column(Modifier.fillMaxWidth()) {
        @Composable fun choices(icons:List<String>) {
            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                for(icon in icons) {
                    val chosen = mine(icon)
                    val scale by animateFloatAsState(if(chosen && motion)1.1f else 1f,label="reactionScale")
                    Box(Modifier.weight(1f).heightIn(min=46.dp)
                        .background(if(chosen)colors.secondaryContainer else Color.Transparent,CircleShape)
                        .semantics { selected=chosen; contentDescription=if(chosen)"Убрать реакцию $icon" else "Поставить реакцию $icon" }
                        .combinedClickable(enabled=enabled,role=Role.Button,
                            onLongClickLabel="Выбрать для двойного касания",
                            onLongClick={
                                quick.value=icon
                                expanded=true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onClick={react(icon)}),contentAlignment=Alignment.Center) {
                        Text(icon,fontSize=22.sp,maxLines=1,modifier=Modifier.graphicsLayer{scaleX=scale;scaleY=scale})
                    }
                }
            }
        }
        choices(ScmReactions.quick)
        TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth().heightIn(min=40.dp)) {
            Text(if(expanded)"Свернуть реакции  ⌃" else "Ещё реакции  ⌄")
        }
        AnimatedVisibility(visible=expanded,
            enter=if(motion)androidx.compose.animation.expandVertically() else androidx.compose.animation.EnterTransition.None,
            exit=if(motion)androidx.compose.animation.shrinkVertically() else androidx.compose.animation.ExitTransition.None) {
            Column {
                for(group in ScmReactions.extra.chunked(4))choices(group)
                Text("Двойное касание  ${quick.value}   ·   Удерживайте эмодзи, чтобы изменить",
                    modifier=Modifier.padding(8.dp),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            }
        }
    }
}
