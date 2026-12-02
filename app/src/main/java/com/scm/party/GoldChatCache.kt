package com.scm.party

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import org.json.JSONObject

/** Device-private, per-account SCM cache. Server revisions are authoritative. */
internal class GoldChatCache(ctx:Context):SQLiteOpenHelper(ctx.applicationContext,"scm_public_chat.db",null,1){
    data class Snapshot(val rows:List<JSONObject>,val revision:Long,val epoch:Long,val pinned:Long)
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE messages (uid INTEGER NOT NULL, mid INTEGER NOT NULL, value TEXT NOT NULL, PRIMARY KEY(uid,mid))")
        db.execSQL("CREATE TABLE state (uid INTEGER PRIMARY KEY, rev INTEGER NOT NULL, epoch INTEGER NOT NULL, pinned INTEGER NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){}
    fun load(uid:Long,limit:Int=50,before:Long=Long.MAX_VALUE):Snapshot{
        val db=readableDatabase
        val rows=mutableListOf<JSONObject>()
        db.rawQuery("SELECT value FROM messages WHERE uid=? AND mid<? ORDER BY mid DESC LIMIT ?",arrayOf(uid.toString(),before.toString(),limit.toString())).use{c->while(c.moveToNext())rows.add(JSONObject(c.getString(0)))}
        db.rawQuery("SELECT rev,epoch,pinned FROM state WHERE uid=?",arrayOf(uid.toString())).use{c->
            return if(c.moveToFirst())Snapshot(rows.asReversed(),c.getLong(0),c.getLong(1),c.getLong(2)) else Snapshot(emptyList(),-1,0,0)
        }
    }
    fun apply(uid:Long,rows:List<JSONObject>,deleted:List<Long>,rev:Long,epoch:Long,pinned:Long,reset:Boolean=false){
        val db=writableDatabase
        db.beginTransaction()
        try{
            if(reset)db.delete("messages","uid=?",arrayOf(uid.toString()))
            for(mid in deleted)db.delete("messages","uid=? AND mid=?",arrayOf(uid.toString(),mid.toString()))
            for(row in rows){
                val mid=row.optLong("id")
                if(mid>0)db.insertWithOnConflict("messages",null,ContentValues().apply{put("uid",uid);put("mid",mid);put("value",row.toString())},SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.insertWithOnConflict("state",null,ContentValues().apply{put("uid",uid);put("rev",rev);put("epoch",epoch);put("pinned",pinned)},SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun clear(uid:Long){val db=writableDatabase;db.beginTransaction();try{db.delete("messages","uid=?",arrayOf(uid.toString()));db.delete("state","uid=?",arrayOf(uid.toString()));db.setTransactionSuccessful()}finally{db.endTransaction()}}
}
