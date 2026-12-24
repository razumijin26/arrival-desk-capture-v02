package com.arrivaldesk.capture

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EngineTest {
    @Test fun barcodesThroughActualFallbackDecoder(){
        val cases=listOf(
            BarcodeFormat.QR_CODE to "ARRIVAL-DESK-FICTIONAL-QR",
            BarcodeFormat.PDF_417 to "ARRIVAL-DESK-FICTIONAL-PDF417",
            BarcodeFormat.CODE_128 to "TEST-12345678",
            BarcodeFormat.DATA_MATRIX to "ARRIVAL-DESK-TEST-DM",
            BarcodeFormat.AZTEC to "ARRIVAL-DESK-TEST-AZTEC",
            BarcodeFormat.EAN_13 to "5901234123457")
        val results=mutableListOf("format,condition,exact,elapsed_ms")
        for((format,expected) in cases){
            val matrix=MultiFormatWriter().encode(expected,format,640,320)
            val w=matrix.width;val h=matrix.height
            for(condition in listOf("clean","low_contrast","inverted","rotated")){
                var pixels=IntArray(w*h){i ->
                    val black=matrix[i%w,i/w]
                    when(condition){
                        "low_contrast"->if(black)0xff626262.toInt() else 0xffb4b4b4.toInt()
                        "inverted"->if(black)0xffffffff.toInt() else 0xff000000.toInt()
                        else->if(black)0xff000000.toInt() else 0xffffffff.toInt()
                    }
                }
                if(condition=="rotated"){
                    val copy=IntArray(w*h);for(y in 0 until h)for(x in 0 until w)copy[x*h+h-1-y]=pixels[y*w+x];pixels=copy
                }
                val start=System.nanoTime()
                val value=ZxingEngine.readPixels(if(condition=="rotated")h else w,if(condition=="rotated")w else h,pixels)
                val exact=value?.raw==expected
                results.add("$format,$condition,$exact,${(System.nanoTime()-start)/1e6}")
            }
        }
        val negative=ZxingEngine.readPixels(640,320,IntArray(640*320){0xffffffff.toInt()})
        assertNull(negative)
        val output=System.getProperty("scanner.barcode.metrics")
        if(output!=null)File(output).writeText(results.joinToString("\n")+"\n")
        println(results.joinToString("\n"))
        assertEquals("All synthetic conditions",cases.size*4,results.drop(1).count{it.contains(",true,")})
    }
    @Test fun telemetryContainsNoPayload(){
        val metrics=ScanMetrics()
        repeat(2010){metrics.record("Auto","Grid",it.toLong(),true)}
        val csv=metrics.csv()
        assertEquals(2001,csv.trimEnd().lines().size)
        assertTrue(csv.contains("0.2.0,Auto,Grid,2009,true"))
        metrics.clear();assertEquals(1,metrics.csv().trimEnd().lines().size)
    }
}
