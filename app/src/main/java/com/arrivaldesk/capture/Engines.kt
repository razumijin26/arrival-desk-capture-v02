package com.arrivaldesk.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.io.File

/** Dedicated MRZ lane owns this engine. No document bytes written to disk. */
class OcrbEngine(private val context: Context) {
    private var tess: TessBaseAPI? = null
    private var attempted = false
    fun read(bitmap: Bitmap): String {
        if (!attempted) {
            attempted = true
            val dir = File(context.filesDir, "tessdata").apply { mkdirs() }
            val model = File(dir, "ocrb_int.traineddata")
            if (!model.exists() || model.length() != 1495162L) {
                context.assets.open("tessdata/ocrb_int.traineddata").use { input ->
                    model.outputStream().use { output -> input.copyTo(output) }
                }
            }
            val fresh = TessBaseAPI()
            if (!fresh.init(context.filesDir.absolutePath, "ocrb_int")) {
                fresh.recycle()
                return ""
            }
            fresh.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            fresh.setVariable("tessedit_char_whitelist", Mrz.SYMBOLS)
            tess = fresh
        }
        val api = tess ?: return ""
        return try {
            api.setImage(bitmap)
            api.utF8Text ?: ""
        } finally { api.clear() }
    }
    fun close() { tess?.recycle(); tess = null }
}

data class CodeRead(val format: String, val raw: String)

/** Fallback decoder. Process untrusted payload strictly as text. */
object ZxingEngine {
    fun read(bitmap: Bitmap): CodeRead? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        return readPixels(bitmap.width,bitmap.height,pixels)
    }
    fun readPixels(width:Int,height:Int,pixels:IntArray):CodeRead? {
        if(width<=0||height<=0||pixels.size!=width*height)return null
        val reader=MultiFormatReader()
        fun attempt(source:com.google.zxing.LuminanceSource):CodeRead? = try {
            val result=reader.decode(BinaryBitmap(HybridBinarizer(source)),mapOf(DecodeHintType.TRY_HARDER to true))
            CodeRead(result.barcodeFormat.toString(),result.text)
        }catch(_:Exception){null}finally{reader.reset()}
        val source=RGBLuminanceSource(width,height,pixels)
        attempt(source)?.let{return it}
        // Stretch narrow luminance range only on a miss. Useful for low-contrast printed codes.
        val gray=source.matrix
        val histogram=IntArray(256)
        gray.forEach{histogram[it.toInt() and 255]++}
        fun percentile(target:Int):Int {
            var total=0
            for(i in histogram.indices){total+=histogram[i];if(total>=target)return i}
            return 255
        }
        val lo=percentile((gray.size/100).coerceAtLeast(1))
        val hi=percentile((gray.size*99/100).coerceAtLeast(1))
        val normalized=if(hi-lo in 10..160) IntArray(gray.size){i->
            val v=(((gray[i].toInt() and 255)-lo)*255/(hi-lo)).coerceIn(0,255)
            (0xff000000.toInt() or (v shl 16) or (v shl 8) or v)
        }else pixels
        if(normalized!==pixels){
            val contrast=RGBLuminanceSource(width,height,normalized)
            attempt(contrast)?.let{return it};attempt(contrast.invert())?.let{return it}
        }
        attempt(source.invert())?.let{return it}
        // Some 1D codes require a horizontal scan. Rotate only on failure.
        val rotated=IntArray(pixels.size)
        for(y in 0 until height)for(x in 0 until width)rotated[x*height+(height-1-y)]=normalized[y*width+x]
        val rotatedSource=RGBLuminanceSource(height,width,rotated)
        return attempt(rotatedSource) ?: attempt(rotatedSource.invert())
    }
}

object PortraitCrop {
    fun crop(bitmap:Bitmap, bounds:Rect):Bitmap? {
        if (bounds.width() < 100 || bounds.height() < 100) return null
        // Retain surrounding portrait context; reject clipping at the frame boundary.
        val marginX=(bounds.width()*.35f).toInt()
        val marginY=(bounds.height()*.40f).toInt()
        val left=bounds.left-marginX;val right=bounds.right+marginX
        val top=bounds.top-marginY;val bottom=bounds.bottom+marginY
        if(left<0||top<0||right>bitmap.width||bottom>bitmap.height)return null
        return Bitmap.createBitmap(bitmap,left,top,right-left,bottom-top)
    }
}

/** Bounded numeric telemetry only; never stores MRZ, barcode payload, image or names. */
class ScanMetrics {
    private val records=ArrayDeque<String>()
    @Synchronized fun record(mode:String,engine:String,ms:Long,hit:Boolean) {
        if(records.size==2000)records.removeFirst()
        records.addLast("0.2.0,$mode,$engine,$ms,$hit")
    }
    @Synchronized fun csv() = "version,mode,engine,elapsed_ms,candidate_found\n"+records.joinToString("\n")+"\n"
    @Synchronized fun clear() = records.clear()
}
