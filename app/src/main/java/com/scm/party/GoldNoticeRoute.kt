package com.scm.party

import android.content.Intent

/** Navigation only. Every destination still obtains its data with the active authenticated session. */
internal data class GoldNoticeRoute(val kind:String,val slot:Int=0,val room:String="",val messageId:Long=0,val staff:StaffNoticeTarget?=null,val sequence:Int=0)

internal fun goldNoticeRoute(kind:String,slot:Int,room:String,event:String,uid:Long,topup:Long,sequence:Int):GoldNoticeRoute?{
    if(event.startsWith("test:"))return GoldNoticeRoute("notifications",sequence=sequence)
    val s=validCollectionSlot(slot)
    val message=event.removePrefix("chat:").takeIf{event.startsWith("chat:")}?.toLongOrNull()?.takeIf{it>0}?:0
    return when(kind){
        "staff_receipt"->if(s!=0&&uid!=0L)GoldNoticeRoute(kind,s,staff=StaffNoticeTarget(s,uid,topup,sequence,event),sequence=sequence)else null
        "chat"->if(room.isBlank()||room=="scm")GoldNoticeRoute(kind,room="scm",messageId=message,sequence=sequence)else GoldNoticeRoute("notifications",sequence=sequence)
        "support"->GoldNoticeRoute(kind,room=room.take(128),messageId=message,sequence=sequence)
        "update"->GoldNoticeRoute(kind,sequence=sequence)
        "receipt"->GoldNoticeRoute(kind,s,sequence=sequence)
        "reminder","reminder_15","reminder_10","reminder_5","collection","collection_opened"->if(s!=0)GoldNoticeRoute("collection",s,sequence=sequence)else null
        "notifications"->GoldNoticeRoute(kind,sequence=sequence)
        else->if(s!=0)GoldNoticeRoute("collection",s,sequence=sequence)else null
    }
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
