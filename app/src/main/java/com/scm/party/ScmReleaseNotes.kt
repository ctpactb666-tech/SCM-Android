package com.scm.party

/** Display routing, not authorization: release notes are not a place for secrets. */
internal fun scmVisibleReleaseNotes(notes:String,role:String?):List<Pair<String,String>>{
    val headings=setOf("Исправлено","Добавлено","Удалено")
    val audiences=mapOf("Все" to "all","Пользователи" to "user","Администрация" to "staff",
        "Администраторы" to "superadmin","Модераторы" to "admin")
    var audience="all"
    var heading=""
    val lines=mutableListOf<String>()
    val result=mutableListOf<Pair<String,String>>()
    fun visible()=when(audience){
        "all"->true
        "user"->role !in listOf("admin","superadmin")
        "staff"->role in listOf("admin","superadmin")
        else->role==audience
    }
    fun flush(){
        val text=lines.joinToString("\n").trim()
        if(text.isNotEmpty()&&visible())result.add(heading to text)
        lines.clear()
    }
    for(raw in notes.lineSequence()){
        val line=raw.trim()
        if(line.startsWith("[")&&line.endsWith("]")){
            flush()
            audience=audiences[line.substring(1,line.length-1)]?:"unknown"
            heading=""
        }else if(line.trimEnd(':') in headings){
            flush();heading=line.trimEnd(':')
        }else lines.add(raw)
    }
    flush()
    return result
}

/** Separate owner input fields; embedded audience markers cannot change the chosen audience. */
internal fun scmComposeReleaseNotes(common:String,user:String,staff:String):String =
    listOf("Все" to common,"Пользователи" to user,"Администрация" to staff)
        .mapNotNull{(audience,body)->
            val safe=body.lineSequence().map{line->if(line.trim().let{it.startsWith("[")&&it.endsWith("]")})"• "+line.trim() else line}.joinToString("\n").trim()
            if(safe.isEmpty())null else "[$audience]\n$safe"
        }.joinToString("\n\n")
