package com.scm.party

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import org.json.JSONObject

/** Encrypted, device-private, per-account SCM cache. Server revisions are authoritative. */
internal class GoldChatCache(ctx:Context):SQLiteOpenHelper(ctx.applicationContext,"scm_public_chat.db",null,2){
    data class Snapshot(val rows:List<JSONObject>,val revision:Long,val epoch:Long,val pinned:Long)
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE messages (uid INTEGER NOT NULL, mid INTEGER NOT NULL, value TEXT NOT NULL, PRIMARY KEY(uid,mid))")
        db.execSQL("CREATE TABLE state (uid INTEGER PRIMARY KEY, rev INTEGER NOT NULL, epoch INTEGER NOT NULL, pinned INTEGER NOT NULL)")
    }
    override fun onConfigure(db:SQLiteDatabase){
        super.onConfigure(db)
        db.rawQuery("PRAGMA secure_delete=ON",null).use{cursor->check(cursor.moveToFirst()&&cursor.getInt(0)==1){"Secure deletion unavailable"}}
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
        // Old plaintext rows are disposable; invalidate the cursor as well so
        // the authoritative server snapshot repopulates the encrypted cache.
        if(oldVersion<2){db.delete("messages",null,null);db.delete("state",null,null)}
    }
    private fun scope(uid:Long,mid:Long)="scm-chat-v2:$uid:$mid"
    fun load(uid:Long,limit:Int=50,before:Long=Long.MAX_VALUE):Snapshot{
        val db=readableDatabase
        require(uid>0&&limit in 1..500)
        val rows=mutableListOf<JSONObject>()
        // Read messages and their delta cursor from the same database snapshot.
        db.beginTransactionNonExclusive()
        try{
            db.rawQuery("SELECT mid,value FROM messages WHERE uid=? AND mid<? ORDER BY mid DESC LIMIT ?",arrayOf(uid.toString(),before.toString(),limit.toString())).use{c->while(c.moveToNext())rows.add(JSONObject(ScmCacheCipher.open(c.getString(1),scope(uid,c.getLong(0)))))}
            val snapshot=db.rawQuery("SELECT rev,epoch,pinned FROM state WHERE uid=?",arrayOf(uid.toString())).use{c->
                if(c.moveToFirst())Snapshot(rows.asReversed(),c.getLong(0),c.getLong(1),c.getLong(2)) else Snapshot(emptyList(),-1,0,0)
            }
            db.setTransactionSuccessful()
            return snapshot
        }finally{db.endTransaction()}
    }
    fun apply(uid:Long,rows:List<JSONObject>,deleted:List<Long>,rev:Long,epoch:Long,pinned:Long,reset:Boolean=false){
        val db=writableDatabase
        db.beginTransaction()
        try{
            if(reset)db.delete("messages","uid=?",arrayOf(uid.toString()))
            for(mid in deleted)db.delete("messages","uid=? AND mid=?",arrayOf(uid.toString(),mid.toString()))
            for(row in rows){
                val mid=row.optLong("id")
                if(mid>0)db.insertWithOnConflict("messages",null,ContentValues().apply{put("uid",uid);put("mid",mid);put("value",ScmCacheCipher.seal(row.toString(),scope(uid,mid)))},SQLiteDatabase.CONFLICT_REPLACE).also{check(it!=-1L){"Chat cache row write failed"}}
            }
            // No full NOT IN list on each delta. Find the first excess row via
            // the (uid,mid) index, then delete only the older range.
            if(rows.isNotEmpty()){
                val cutoff=db.rawQuery("SELECT mid FROM messages WHERE uid=? ORDER BY mid DESC LIMIT 1 OFFSET 100000",arrayOf(uid.toString())).use{if(it.moveToFirst())it.getLong(0) else null}
                if(cutoff!=null)db.delete("messages","uid=? AND mid<=?",arrayOf(uid.toString(),cutoff.toString()))
            }
            db.insertWithOnConflict("state",null,ContentValues().apply{put("uid",uid);put("rev",rev);put("epoch",epoch);put("pinned",pinned)},SQLiteDatabase.CONFLICT_REPLACE).also{check(it!=-1L){"Chat cache cursor write failed"}}
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    // Do not advance the delta cursor until the server supplies its next revision.
    fun removeConfirmed(uid:Long,ids:Set<Long>){
        require(uid>0)
        val db=writableDatabase
        db.beginTransaction()
        try{
            for(mid in ids){
                db.delete("messages","uid=? AND mid=?",arrayOf(uid.toString(),mid.toString()))
                db.execSQL("UPDATE state SET pinned=0 WHERE uid=? AND pinned=?",arrayOf(uid,mid))
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun clear(uid:Long){val db=writableDatabase;db.beginTransaction();try{db.delete("messages","uid=?",arrayOf(uid.toString()));db.delete("state","uid=?",arrayOf(uid.toString()));db.setTransactionSuccessful()}finally{db.endTransaction()}}
}
