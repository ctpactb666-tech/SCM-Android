package com.scm.party

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext

/** Decode the detailed transparent emblems at a bounded size for navigation. */
@Composable internal fun ScmCityIcon(@DrawableRes resource:Int, modifier:Modifier=Modifier) {
    val resources=LocalContext.current.resources
    val bitmap=remember(resources,resource) {
        BitmapFactory.decodeResource(resources,resource,BitmapFactory.Options().apply { inSampleSize=4 })?.asImageBitmap()
    }
    if(bitmap!=null) Image(bitmap=bitmap,contentDescription=null,modifier=modifier)
}
