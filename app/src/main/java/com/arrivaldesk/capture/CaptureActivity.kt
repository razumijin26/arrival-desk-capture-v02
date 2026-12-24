package com.arrivaldesk.capture

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

class CaptureActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val uiExecutor by lazy { ContextCompat.getMainExecutor(this) }
    private val mrzWorker = Executors.newSingleThreadExecutor()
    private val codeWorker = Executors.newSingleThreadExecutor()
    private val portraitWorker = Executors.newSingleThreadExecutor()
    private val mrzBusy = AtomicBoolean(false)
    private val gridPending = AtomicBoolean(false)
    private val codeBusy = AtomicBoolean(false)
    private val portraitBusy = AtomicBoolean(false)
    private val metrics = ScanMetrics()
    private val ocrb by lazy { OcrbEngine(applicationContext) }
    private val faceClient by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(.12f).build()) }
    @Volatile private var selectedEngine = "Adaptive"
    @Volatile private var preferredEngine = ""
    @Volatile private var attempts = 0
    @Volatile private var portraitReady = false
    private var lastCodeFrame = 0L
    private var lastPortraitFrame = 0L
    private var codeAttempts = 0
    private lateinit var portraitView: ImageView
    private lateinit var portraitLabel: TextView
    private val exportMetrics = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if(uri!=null) runCatching { contentResolver.openOutputStream(uri)?.use { it.write(metrics.csv().toByteArray()) } }
    }
    private val generation = AtomicInteger(0)
    private val barcodeClient by lazy { BarcodeScanning.getClient() }
    private val textClient by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    @Volatile private var enabled = false
    @Volatile private var gridReady = false
    @Volatile private var hint = "Auto"
    @Volatile private var awaitingReview = false
    @Volatile private var cameraReady = false
    @Volatile private var disposed = false
    private var previous = ""
    private var repeated = 0
        private val seenBarcodes = mutableSetOf<String>()
    private var candidate: Mrz.Result? = null
    private var barcodeCount = 0
    private lateinit var preview: PreviewView
    private lateinit var guide: GuideView
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var barcodeText: TextView
    private lateinit var mrzText: EditText
    private lateinit var start: Button
    private lateinit var approve: Button
    private lateinit var grid: WebView
    private var bindingCamera = false
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) bindCamera() else status.text = "Camera permission denied. Allow Camera in Android Settings to test."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Avoid saving any text from the session in automatic view-state restoration.
        buildUi()
        prepareGrid()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) bindCamera()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun dp(n: Int) = (resources.displayMetrics.density*n).roundToInt()
    private fun label(text: String, size: Float=14f) = TextView(this).apply { this.text=text;textSize=size;setTextColor(Color.rgb(32,49,43));setTextIsSelectable(false) }
    private fun button(text: String, click: ()->Unit)=Button(this).apply { this.text=text;isAllCaps=false;setOnClickListener { click() } }
    private fun buildUi() {
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(6),dp(8),dp(6));setBackgroundColor(Color.rgb(242,246,244));isSaveEnabled=false }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
        header.addView(label("Arrival Desk Capture  0.2",18f).apply { setTypeface(null,android.graphics.Typeface.BOLD) },LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
        header.addView(label("ENGINE LAB · TEST DOCUMENTS",12f))
        root.addView(header)
        val body=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        val frame=FrameLayout(this).apply { setBackgroundColor(Color.rgb(22,34,39)) }
        preview=PreviewView(this).apply { scaleType=PreviewView.ScaleType.FILL_CENTER; implementationMode=PreviewView.ImplementationMode.COMPATIBLE }
        guide=GuideView(this)
        frame.addView(preview,FrameLayout.LayoutParams(-1,-1))
        frame.addView(guide,FrameLayout.LayoutParams(-1,-1))
        body.addView(frame,LinearLayout.LayoutParams(0,-1,1.5f).apply{setMargins(0,dp(5),dp(8),0)})
        val scroll=ScrollView(this).apply { isFillViewport=true;isSaveEnabled=false }
        val side=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(5),dp(8),dp(5));setBackgroundColor(Color.WHITE);isSaveEnabled=false }
        val format=Spinner(this)
        val options=listOf("Auto","TD3","TD2","TD1","Barcode","Portrait")
        format.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,options)
        format.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:AdapterView<*>?){}
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){
                val selected=options[position];if(hint==selected)return
                hint=selected;guide.format=selected;resetDocument(true)
            }
        }
        side.addView(format)
        val engines=Spinner(this)
        val engineOptions=listOf("Adaptive","Grid","Grid flat","OCR-B","ML Kit")
        engines.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,engineOptions)
        engines.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:AdapterView<*>?) {}
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                val choice=engineOptions[position]
                if(choice!=selectedEngine){selectedEngine=choice;resetDocument(false)}
            }
        }
        side.addView(engines)
        val controls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        start=button("Start") { if(enabled) stopScan() else startScan() }
        controls.addView(start,LinearLayout.LayoutParams(0,-2,1f))
        controls.addView(button("Next") { resetDocument(true) },LinearLayout.LayoutParams(0,-2,1f))
        side.addView(controls)
        status=label("Waiting for camera…",14f)
        details=label("Grid initializing · no images saved",12f)
        side.addView(status);side.addView(details)
        side.addView(label("MRZ review",15f).apply { setTypeface(null,android.graphics.Typeface.BOLD) })
        mrzText=EditText(this).apply { textSize=13f;typeface=android.graphics.Typeface.MONOSPACE;setLines(3);isSaveEnabled=false;importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO;inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;setHint("Validated candidate appears here");setSingleLine(false) }
        side.addView(mrzText,LinearLayout.LayoutParams(-1,-2))
        approve=button("Confirm reviewed MRZ") { confirm() }.apply { isEnabled=false }
        side.addView(approve)
        side.addView(label("Barcode results",15f).apply { setTypeface(null,android.graphics.Typeface.BOLD) })
        barcodeText=label("No codes registered",13f)
        side.addView(barcodeText)
        portraitLabel=label("Portrait capture · choose Portrait mode",13f)
        portraitView=ImageView(this).apply { adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;visibility=View.GONE }
        side.addView(portraitLabel)
        side.addView(portraitView,LinearLayout.LayoutParams(-1,dp(150)))
        side.addView(button("Export performance CSV") { exportMetrics.launch("scanner_metrics_v02.csv") })
        side.addView(button("Clear session") { resetDocument(true) })
        side.addView(label("QR / PDF417 / barcodes · review MRZ and portrait. Metrics never contain document data.",12f))
        scroll.addView(side);body.addView(scroll,LinearLayout.LayoutParams(0,-1,1f))
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        grid=WebView(this).apply { alpha=0f;isSaveEnabled=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        root.addView(grid,LinearLayout.LayoutParams(1,1))
        setContentView(root)
        // Respect Android 15+ edge-to-edge insets.
        root.setOnApplyWindowInsetsListener { v,insets ->
            val i=insets.systemWindowInsetLeft;val j=insets.systemWindowInsetTop
            v.setPadding(dp(8)+i,dp(6)+j,dp(8)+insets.systemWindowInsetRight,dp(6)+insets.systemWindowInsetBottom)
            insets
        }
        root.requestApplyInsets()
    }

    @Suppress("SetJavaScriptEnabled")
    private fun prepareGrid() {
        grid.settings.apply {
            javaScriptEnabled=true
            domStorageEnabled=false
            allowFileAccess=false
            allowContentAccess=false
            blockNetworkLoads=true
            javaScriptCanOpenWindowsAutomatically=false
            setSupportMultipleWindows(false)
        }
        grid.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView?,request:WebResourceRequest?)=true
            override fun onPageFinished(view:WebView?,url:String?) {
                if(url=="file:///android_asset/grid.html"){
                    view?.evaluateJavascript("typeof readGridBase64 === 'function'") { ready ->
                        gridReady=ready=="true"
                        if(!disposed) details.text=if(gridReady)"Grid ready · bundled recognition" else "Grid unavailable · native OCR fallback"
                    }
                }
            }
        }
        grid.loadUrl("file:///android_asset/grid.html")
    }

    private fun bindCamera() {
        if(disposed||bindingCamera||cameraReady)return
        bindingCamera=true
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            if(disposed)return@addListener
            try {
                provider=future.get()
                preview.doOnLayout {
                    if(disposed)return@doOnLayout
                    try{
                        val viewPort=preview.viewPort ?: error("Camera view not measured")
                        val p=Preview.Builder().build().also{it.setSurfaceProvider(preview.surfaceProvider)}
                        val a=ImageAnalysis.Builder()
                            .setTargetResolution(Size(1920,1080))
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .build()
                        a.setAnalyzer(executor,::analyze)
                        val group=UseCaseGroup.Builder().addUseCase(p).addUseCase(a).setViewPort(viewPort).build()
                        provider?.unbindAll()
                        provider?.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,group)
                        analysis=a;cameraReady=true;bindingCamera=false
                        status.text="Rear camera ready. Tap Start."
                    }catch(e:Exception){bindingCamera=false;status.text="Rear camera failed: "+e.javaClass.simpleName}
                }
            }catch(e:Exception){bindingCamera=false;status.text="Camera initialization failed: "+e.javaClass.simpleName}
        },uiExecutor)
    }

    private fun startScan(){
        if(!cameraReady){
            if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)cameraPermission.launch(Manifest.permission.CAMERA)
            else bindCamera()
            return
        }
        enabled=true;generation.incrementAndGet();start.text="Pause";status.text="Scanning… align the document."
    }
    private fun stopScan(){
        enabled=false;generation.incrementAndGet();previous="";repeated=0;preferredEngine="";attempts=0;start.text="Start";status.text="Paused"
    }
    private fun resetDocument(clearBarcodes:Boolean){
        generation.incrementAndGet();candidate=null;awaitingReview=false;previous="";repeated=0
        preferredEngine="";attempts=0;portraitReady=false;portraitView.setImageDrawable(null);portraitView.visibility=View.GONE;portraitLabel.text="Portrait capture · choose Portrait mode"
        guide.ready=false;mrzText.text.clear();approve.isEnabled=false
        if(clearBarcodes){seenBarcodes.clear();barcodeCount=0;barcodeText.text="No codes registered"}
        status.text=if(enabled)"Ready for next document" else "Paused · tap Start"
    }
    private fun confirm(){
        val parsed=Mrz.parse(mrzText.text.toString())
        if(!parsed.valid){status.text="Edited MRZ does not pass validation. Check every character.";return}
        if(candidate==null)return
        approve.isEnabled=false;status.text="Confirmed locally. Remove document and tap Next."
    }

    private fun active(epoch:Int)=enabled&&!disposed&&epoch==generation.get()

    private fun displayBitmap(image:ImageProxy):Bitmap {
        val b=image.toBitmap()
        val rect=image.cropRect
        val l=rect.left.coerceIn(0,b.width-1);val t=rect.top.coerceIn(0,b.height-1)
        val r=rect.right.coerceIn(l+1,b.width);val bottom=rect.bottom.coerceIn(t+1,b.height)
        val crop=Bitmap.createBitmap(b,l,t,r-l,bottom-t)
        val rotation=image.imageInfo.rotationDegrees
        return if(rotation==0)crop else Bitmap.createBitmap(crop,0,0,crop.width,crop.height,Matrix().apply{postRotate(rotation.toFloat())},true)
    }
    private fun analyze(image:ImageProxy) {
        val now=SystemClock.elapsedRealtime()
        if(!enabled||disposed){image.close();return}
        val epoch=generation.get();val format=hint
        val doMrz=format!="Barcode"&&format!="Portrait"&&!awaitingReview&&mrzBusy.compareAndSet(false,true)
        val doCode=(format=="Auto"||format=="Barcode")&&now-lastCodeFrame>=180&&codeBusy.compareAndSet(false,true)
        val doPortrait=format=="Portrait"&&!portraitReady&&now-lastPortraitFrame>=160&&portraitBusy.compareAndSet(false,true)
        if(!doMrz&&!doCode&&!doPortrait){image.close();return}
        if(doCode)lastCodeFrame=now
        if(doPortrait)lastPortraitFrame=now
        val bitmap=try { displayBitmap(image) }catch(_:Exception){
            if(doMrz)mrzBusy.set(false);if(doCode)codeBusy.set(false);if(doPortrait)portraitBusy.set(false)
            return
        }finally{image.close()}
        // Each lane owns one in-flight frame. CameraX discards older frames under load.
        if(doMrz)try{mrzWorker.execute{
            try{if(active(epoch))runMrz(bitmap,format,epoch,now)}finally{mrzBusy.set(false)}
        }}catch(_:java.util.concurrent.RejectedExecutionException){mrzBusy.set(false)}
        if(doCode)try{codeWorker.execute{
            try{if(active(epoch))runBarcode(bitmap,format,epoch)}finally{codeBusy.set(false)}
        }}catch(_:java.util.concurrent.RejectedExecutionException){codeBusy.set(false)}
        if(doPortrait)try{portraitWorker.execute{
            try{if(active(epoch))runPortrait(bitmap,epoch)}finally{portraitBusy.set(false)}
        }}catch(_:java.util.concurrent.RejectedExecutionException){portraitBusy.set(false)}
    }
    private fun runMrz(bitmap:Bitmap,format:String,epoch:Int,frameStart:Long){
        val r=GuideSpec.rect(bitmap.width,bitmap.height,format)
        val x=r.left.roundToInt().coerceIn(0,bitmap.width-1)
        val y=r.top.roundToInt().coerceIn(0,bitmap.height-1)
        val w=r.width().roundToInt().coerceIn(1,bitmap.width-x)
        val h=r.height().roundToInt().coerceIn(1,bitmap.height-y)
        val crop=Bitmap.createBitmap(bitmap,x,y,w,h)
        val order=if(gridReady)listOf("Grid flat","Grid","OCR-B","ML Kit") else listOf("OCR-B","ML Kit")
        // Adaptive chooses one reader per frame, rather than blocking on all readers.
        val engine=if(selectedEngine!="Adaptive")selectedEngine else preferredEngine.ifEmpty{order[attempts%order.size]}
        val started=SystemClock.elapsedRealtime()
        val best=runCatching {
            when(engine){
                "Grid","Grid flat" -> readGrid(crop,format,engine=="Grid flat")?.let{g ->
                    Mrz.parse(g.optString("raw")).takeIf{it.valid&&(format=="Auto"||it.format==format)&&g.optDouble("penalty",1.0)<0.29}
                }
                "OCR-B" -> Mrz.candidates(ocrb.read(crop),format).singleOrNull()
                else -> Mrz.candidates(Tasks.await(textClient.process(InputImage.fromBitmap(crop,0))).text,format).singleOrNull()
            }
        }.getOrNull()
        val elapsed=SystemClock.elapsedRealtime()-started
        metrics.record(format,engine,elapsed,best!=null)
        // Publish before releasing the lane so repeated candidates use fresh frame results, in order.
        val done=CountDownLatch(1)
        uiExecutor.execute{
            try {
                if(!active(epoch)||awaitingReview)return@execute
                details.text="$engine · ${elapsed} ms · frame ${SystemClock.elapsedRealtime()-frameStart} ms"
                if(best==null){
                    preferredEngine="";attempts++;previous="";repeated=0;guide.ready=false
                    status.text="Align all characters. Trying next reader…";return@execute
                }
                preferredEngine=engine
                repeated=if(previous==best.raw)repeated+1 else 1;previous=best.raw
                status.text="Checksum pass $repeated/2 · $engine"
                if(repeated>=2){
                    candidate=best;awaitingReview=true;guide.ready=true;mrzText.setText(best.raw);approve.isEnabled=true
                    status.text="Candidate ready · ${best.format}. Verify every character."
                }
            }finally{done.countDown()}
        }
        done.await(1,TimeUnit.SECONDS)
    }
    private fun runBarcode(bitmap:Bitmap,format:String,epoch:Int){
        val started=SystemClock.elapsedRealtime()
        val found=runCatching{Tasks.await(barcodeClient.process(InputImage.fromBitmap(bitmap,0)))}.getOrDefault(emptyList())
        metrics.record(format,"ML Kit codes",SystemClock.elapsedRealtime()-started,found.isNotEmpty())
        if(!active(epoch))return
        if(found.isNotEmpty()){
            uiExecutor.execute{if(active(epoch))found.forEach(::registerBarcode)}
            return
        }
        // Secondary decoder only on periodic misses. Never stalls the independent MRZ lane.
        if(codeAttempts++%2!=0)return
        val t=SystemClock.elapsedRealtime()
        val alt=runCatching{ZxingEngine.read(bitmap)}.getOrNull()
        metrics.record(format,"ZXing",SystemClock.elapsedRealtime()-t,alt!=null)
        if(alt!=null) uiExecutor.execute{if(active(epoch))registerCode(alt.format,alt.raw)}
    }
    private fun runPortrait(bitmap:Bitmap,epoch:Int){
        val started=SystemClock.elapsedRealtime()
        val faces=runCatching{Tasks.await(faceClient.process(InputImage.fromBitmap(bitmap,0)))}.getOrDefault(emptyList())
        // This detects a face-shaped region only. No biometric identification or matching.
        val photo=if(faces.size==1)PortraitCrop.crop(bitmap,faces.single().boundingBox) else null
        metrics.record("Portrait","ML Kit face crop",SystemClock.elapsedRealtime()-started,photo!=null)
        uiExecutor.execute{
            if(!active(epoch)||portraitReady)return@execute
            if(photo==null){status.text="Center one printed portrait, move closer and avoid clipping.";return@execute}
            portraitReady=true;guide.ready=true;portraitView.setImageBitmap(photo);portraitView.visibility=View.VISIBLE
            portraitLabel.text="Portrait candidate · inspect crop";status.text="Portrait captured. Tap Next to retake."
        }
    }

    /** Local asset JS only. Gray raster sent through evaluateJavascript; no network or image files. */
    private fun readGrid(bitmap:Bitmap,format:String,flat:Boolean):JSONObject?{
        if(!gridReady||disposed||!gridPending.compareAndSet(false,true))return null
        val scale=minOf(1.0,1100.0/bitmap.width, kotlin.math.sqrt(390000.0/(bitmap.width.toDouble()*bitmap.height)))
        val w=(bitmap.width*scale).roundToInt().coerceAtLeast(1);val h=(bitmap.height*scale).roundToInt().coerceAtLeast(1)
        val b=if(w==bitmap.width&&h==bitmap.height)bitmap else Bitmap.createScaledBitmap(bitmap,w,h,true)
        val pixels=IntArray(w*h);b.getPixels(pixels,0,w,0,0,w,h)
        val grey=ByteArray(w*h){i->val p=pixels[i];(((p shr 16 and 255)*77+(p shr 8 and 255)*150+(p and 255)*29) shr 8).toByte()}
        val data=Base64.encodeToString(grey,Base64.NO_WRAP)
        val latch=CountDownLatch(1)
        val ref=java.util.concurrent.atomic.AtomicReference<JSONObject?>()
        val f=if(format=="Auto")"auto" else format
        uiExecutor.execute{
            if(disposed||!enabled){gridPending.set(false);latch.countDown();return@execute}
            grid.evaluateJavascript("readGridBase64('$data',$w,$h,'$f',$flat)"){json->
                ref.set(runCatching{JSONObject(json)}.getOrNull());gridPending.set(false);latch.countDown()
            }
        }
        return if(latch.await(1800,TimeUnit.MILLISECONDS))ref.get() else null
    }
    private fun registerBarcode(b:Barcode){
        val raw=b.rawValue ?: return
        if(raw.isEmpty()||raw.length>8192)return
        val name=when(b.format){
            Barcode.FORMAT_QR_CODE->"QR"
            Barcode.FORMAT_PDF417->"PDF417"
            Barcode.FORMAT_CODE_128->"Code128"
            Barcode.FORMAT_CODE_39->"Code39"
            Barcode.FORMAT_DATA_MATRIX->"Data Matrix"
            Barcode.FORMAT_AZTEC->"Aztec"
            Barcode.FORMAT_EAN_13->"EAN13"
            Barcode.FORMAT_EAN_8->"EAN8"
            Barcode.FORMAT_UPC_A->"UPC-A"
            else->"Barcode ${b.format}"
        }
        registerCode(name,raw)
    }
    private fun registerCode(name:String,raw:String){
        if(raw.isEmpty()||raw.length>8192)return
        val key=name.uppercase().replace("_","").replace(" ","").replace("-","").removeSuffix("CODE")
        if(!seenBarcodes.add("$key\u0000$raw"))return
        barcodeCount++
        val old=if(barcodeCount==1) "" else barcodeText.text.toString()
        barcodeText.text=("${barcodeCount}: $name\n"+raw+"\n\n"+old).take(16000)
    }
    override fun onPause(){super.onPause();stopScan();resetDocument(true)}
    override fun onDestroy(){
        disposed=true;enabled=false;generation.incrementAndGet()
        analysis?.clearAnalyzer();provider?.unbindAll();executor.shutdownNow()
        // Shutdown after the in-flight operation has finished. Close native model on its owner lane.
        runCatching{mrzWorker.execute{runCatching{ocrb.close()};runCatching{textClient.close()}}}
        runCatching{codeWorker.execute{runCatching{barcodeClient.close()}}}
        runCatching{portraitWorker.execute{runCatching{faceClient.close()}}}
        mrzWorker.shutdown();codeWorker.shutdown();portraitWorker.shutdown()
        grid.destroy()
        super.onDestroy()
    }
}
