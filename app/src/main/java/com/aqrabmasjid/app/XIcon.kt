package com.aqrabmasjid.app

import android.content.Context
import android.graphics.drawable.Drawable

/** X inside a circle (like Gboard), in any color and size. */
object XIcon {
    fun get(ctx: Context, color: Int, sizePx: Int): Drawable =
        ctx.getDrawable(R.drawable.ic_close)!!.mutate().apply { setTint(color); setBounds(0, 0, sizePx, sizePx) }
}
