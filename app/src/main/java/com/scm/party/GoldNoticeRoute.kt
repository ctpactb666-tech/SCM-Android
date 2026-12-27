package com.scm.party

import android.content.Intent
import org.json.JSONObject

/** Navigation only. Every destination still obtains its data with the active authenticated session. */
internal data class GoldNoticeRoute(val kind:String,val slot:Int=0,val room:String="",val messageId:Long=0,val staff:StaffNoticeTarget?=null,val sequence:Int=0,val eventId:String="")

internal fun goldNoticeRoute(kind:String,slot:Int,room:String,event:String,uid:Long,topup:Long,sequence:Int):GoldNoticeRoute?{
    if(event.startsWith("test:"))return GoldNoticeRoute("notifications",sequence=sequence)
    if(kind=="broadcast"&&event.startsWith("broadcast:reset_staff_"))return GoldNoticeRoute("credential_review",sequence=sequence,eventId=event)
    if(kind=="broadcast"&&event.startsWith("broadcast:reset_owner_"))return GoldNoticeRoute("credential_owner",sequence=sequence,eventId=event)
    val s=validCollectionSlot(slot)
    val message=event.removePrefix("chat:").takeIf{event.startsWith("chat:")}?.toLongOrNull()?.takeIf{it>0}?:0
    return (when(kind){
        "staff_receipt"->if(s!=0&&uid!=0L)GoldNoticeRoute(kind,s,staff=StaffNoticeTarget(s,uid,topup,sequence,event),sequence=sequence)else null
        "direct"->if(runCatching{java.util.UUID.fromString(room).toString()==room}.getOrDefault(false))GoldNoticeRoute("direct",room=room,sequence=sequence)else null
        "chat"->if(room.isBlank()||room=="scm")GoldNoticeRoute(kind,room="scm",messageId=message,sequence=sequence)else GoldNoticeRoute("notifications",sequence=sequence)
        "support"->GoldNoticeRoute(kind,room=room.take(128),messageId=message,sequence=sequence)
        "update"->GoldNoticeRoute(kind,sequence=sequence)
        "invite","receipt"->GoldNoticeRoute(kind,s,sequence=sequence)
        "reminder","reminder_15","reminder_10","reminder_5","collection","collection_opened"->if(s!=0)GoldNoticeRoute("collection",s,sequence=sequence)else null
        "login_lock","broadcast","notifications"->GoldNoticeRoute(kind,sequence=sequence)
        else->if(s!=0)GoldNoticeRoute("collection",s,sequence=sequence)else null
    })?.copy(eventId=event)
}

internal fun goldNoticeUpdateCode(row:JSONObject):Long = row.optLong("version_code",0).takeIf{it>0} ?: row.str("id").takeIf{it.startsWith("update:")}?.removePrefix("update:")?.toLongOrNull() ?: 0L
internal fun goldNoticeVisible(row:JSONObject,installed:Long,staff:Boolean,now:Long):Boolean {
    val kind=row.str("kind")
    if(row.has("expires")&&row.optDouble("expires")<=now)return false
    if(kind=="staff_receipt")return staff
    if(kind=="update")return goldNoticeUpdateCode(row)>installed && !row.optBoolean("read")
    return !row.optBoolean("read")
}
internal fun goldNoticeFromIntent(intent:Intent,sequence:Int):GoldNoticeRoute?{
    val kind=when{
        intent.getBooleanExtra("scm_staff_receipt",false)->"staff_receipt"
        intent.getBooleanExtra("scm_open_updates",false)->"update"
        else->intent.getStringExtra("scm_notice_kind").orEmpty()
    }
    return goldNoticeRoute(kind,intent.getIntExtra(ScmNotifications.EXTRA_SLOT,0),intent.getStringExtra("scm_notice_room").orEmpty(),
        intent.getStringExtra("scm_notice_event").orEmpty().ifBlank{intent.getStringExtra("scm_staff_event").orEmpty()},
        intent.getLongExtra("scm_target_uid",0),intent.getLongExtra("scm_topup_id",0),sequence)
}

/** A notification identifies a particular receipt, not just its owner. */
internal fun staffReceiptMatchesNotice(row:JSONObject,target:StaffNoticeTarget):Boolean{
    if(row.str("status")!="pending"||row.optInt("slot")!=target.slot||row.optLong("uid")!=target.uid||row.optLong("topup_id")!=target.topupId)return false
    if(!target.eventId.startsWith("staff_receipt:"))return false
    return !row.optBoolean("legacy")&&staffApplicationTarget(row).eventId==target.eventId
}
