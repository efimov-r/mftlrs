/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.util

import android.graphics.Typeface
import android.widget.TextView

var TextView.isBold: Boolean
    get() = typeface.isBold
    set(value) {
        val typeface = typeface
        if (typeface.isBold == value) {
            return
        }
        val style = if (value) {
            typeface.style or Typeface.BOLD
        } else {
            typeface.style andInv Typeface.BOLD
        }
        // Workaround insane behavior in TextView#setTypeface(Typeface, int).
        if (style > 0) {
            setTypeface(typeface, style)
        } else {
            setTypeface(Typeface.create(typeface, style), style)
        }
    }

var TextView.isItalic: Boolean
    get() = typeface.isItalic
    set(value) {
        val typeface = typeface
        if (typeface.isItalic == value) {
            return
        }
        val style = if (value) {
            typeface.style or Typeface.ITALIC
        } else {
            typeface.style andInv Typeface.ITALIC
        }
        // Workaround insane behavior in TextView#setTypeface(Typeface, int).
        if (style > 0) {
            setTypeface(typeface, style)
        } else {
            setTypeface(Typeface.create(typeface, style), style)
        }
    }

fun TextView.setSpanClickable() {
    val wasClickable = isClickable
    val wasLongClickable = isLongClickable
    movementMethod = ClickableMovementMethod
    // Reset for TextView.fixFocusableAndClickableSettings(). We don't want View.onTouchEvent()
    // to consume touch events.
    isClickable = wasClickable
    isLongClickable = wasLongClickable
}

fun TextView.setSpanClickableAndTextSelectable() {
    setTextIsSelectable(true)
    movementMethod = ClickableArrowKeyMovementMethod
}
