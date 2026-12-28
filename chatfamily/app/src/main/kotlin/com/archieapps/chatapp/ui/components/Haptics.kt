package com.archieapps.chatapp.ui.components

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator

fun vibrateLightly(context: Context) {
    context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(50, 30))
}
