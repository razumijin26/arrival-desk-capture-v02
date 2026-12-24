package com.arrivaldesk.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.min

object GuideSpec {
    fun rect(width: Int,height:Int,format:String):RectF{
        val w=width*0.92f
        val ratio=when(format){"TD1"->4.1f;"TD2"->6f;"TD3"->7f;else->4.6f}
        val h=min(height*0.86f,w/ratio)
        return if(format=="Barcode"||format=="Portrait") RectF(width*.09f,height*.12f,width*.91f,height*.88f)
        else RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
    }
}
class GuideView(context:Context):View(context){
    var format="Auto";set(value){field=value;invalidate()}
    var ready=false;set(value){field=value;invalidate()}
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c:Canvas){
        super.onDraw(c)
        val r=GuideSpec.rect(width,height,format)
        p.color=0x66000000;p.style=Paint.Style.FILL
        c.drawRect(0f,0f,width.toFloat(),r.top,p);c.drawRect(0f,r.bottom,width.toFloat(),height.toFloat(),p)
        c.drawRect(0f,r.top,r.left,r.bottom,p);c.drawRect(r.right,r.top,width.toFloat(),r.bottom,p)
        p.style=Paint.Style.STROKE;p.strokeWidth=3f*resources.displayMetrics.density
        p.color=if(ready)Color.rgb(45,224,140)else Color.rgb(255,190,72)
        c.drawRoundRect(r,8f,8f,p)
        p.style=Paint.Style.FILL;p.textSize=14f*resources.displayMetrics.scaledDensity
        val label=if(format=="Portrait")"Center one document portrait" else if(format=="Barcode")"Place QR / barcode in view" else if(ready)"Candidate ready — verify" else "Align all MRZ lines · $format"
        c.drawText(label,r.left+6f,(r.top-8f).coerceAtLeast(p.textSize),p)
    }
}
