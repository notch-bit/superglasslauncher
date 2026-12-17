package com.glass.launcher

import android.content.Context
import android.util.AttributeSet
import android.view.DragEvent
import android.widget.EditText

/**
 * EditText accepts text drags by default, which would make the (closing) app drawer "claim"
 * drops meant for the home screen. This one never takes part in drag and drop.
 */
class NoDropEditText @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : EditText(ctx, attrs) {
    override fun onDragEvent(event: DragEvent): Boolean = false
}
