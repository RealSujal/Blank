package com.app.shadetube.ui.nowplaying

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.catalog.Track
import com.app.shadetube.ui.theme.ShadeTheme
import com.app.shadetube.ui.components.*
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.*
import android.widget.Toast
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import java.io.File
import com.app.shadetube.ui.sheets.TrackLinks

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorySheet(track:Track, cover:String?, lines:String, credit:Boolean=false, dismiss:()->Unit) {
    val ctx = LocalContext.current
    val link = TrackLinks.url(track)
    val scope = rememberCoroutineScope()
    val tint = ShadeTheme.accent.accent.toArgb()
    var busy by remember { mutableStateOf(false) }
    val card by produceState<Bitmap?>(null,track.id,cover,lines,tint,credit) {
        val image = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(cover)
            .allowHardware(false).size(768).build()).image?.toBitmap()
        value = withContext(Dispatchers.Default) {
            storyBitmap(ctx,image,track,lines,tint,credit)
        }
    }
    fun message(s:String) = Toast.makeText(ctx,s,Toast.LENGTH_SHORT).show()
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png")
    ) { destination ->
        val bitmap = card
        if (destination != null && bitmap != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(ctx.contentResolver.openOutputStream(destination)).use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                }
                message("Card saved")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message("Couldn’t save the card") }
            finally { busy=false }
        }
    }
    fun send(story:Boolean) {
        val bitmap = card ?: return
        busy=true
        scope.launch {
            try {
                val uri=withContext(Dispatchers.IO) {
                    val dir=File(ctx.cacheDir,"shared").apply { mkdirs() }
                    dir.listFiles()?.filter { it.name.startsWith("story-") && it.lastModified()<System.currentTimeMillis()-86400000 }?.forEach { it.delete() }
                    val file=File.createTempFile("story-", ".png",dir)
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
                    FileProvider.getUriForFile(ctx,ctx.packageName+".fileprovider",file)
                }
                val share=Intent(Intent.ACTION_SEND).apply {
                    type="image/png"
                    putExtra(Intent.EXTRA_STREAM,uri)
                    putExtra(Intent.EXTRA_TEXT,link)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                if(story) {
                    TrackLinks.copy(ctx,link)
                    message("Spotify URL copied for the Link sticker")
                    try {
                        ctx.startActivity(Intent("com.instagram.share.ADD_TO_STORY").apply {
                            setPackage("com.instagram.android")
                            setDataAndType(uri,"image/png")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            putExtra("content_url",link)
                        })
                        return@launch
                    } catch (_: android.content.ActivityNotFoundException) { /* Use Android sharing below. */ }
                }
                ctx.startActivity(Intent.createChooser(share,"Share card"))
            } catch (e:CancellationException) { throw e }
            catch (_:Exception) { message("Couldn’t share the card. Try again.") }
            finally { busy=false }
        }
    }
    ModalBottomSheet(onDismissRequest=dismiss, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(if(lines.isBlank()) "Share song" else "Share lyrics", style=MaterialTheme.typography.headlineSmall)
            card?.let { Image(it.asImageBitmap(),"Story preview",Modifier.width(154.dp).aspectRatio(9f/16).clip(RoundedCornerShape(16.dp))) }
                ?: CircularProgressIndicator()
            Text("Stories copies the Spotify URL. Paste it into Instagram’s Link sticker for a tappable link.",fontSize=14.sp)
            Button({send(true)},Modifier.fillMaxWidth(),enabled=card!=null && !busy) { Text("Instagram Stories") }
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                TextButton({ TrackLinks.share(ctx,track,link) }) { Text("Share link") }
                Row {
                TextButton({ save.launch("Blank-story.png") },enabled=card!=null && !busy) { Text("Save") }
                TextButton({ TrackLinks.copy(ctx,link);message("Spotify link copied") }) { Text("Copy link") }
                TextButton({send(false)},enabled=card!=null && !busy) { Text("Share image") }
                }
            }
        }
    }
}

private fun storyBitmap(ctx:android.content.Context, cover:Bitmap?, track:Track, lines:String, tint:Int, credit:Boolean):Bitmap {
    val out=Bitmap.createBitmap(1080,1920,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(out)
    val inter=ctx.resources.getFont(R.font.inter)
    val heavy=Typeface.create(inter,750,false)
    val regular=Typeface.create(inter,450,false)
    val p=TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val seed=cover?.let { com.app.shadetube.ui.theme.ArtworkAccent.pick(it) } ?: tint
    val base=androidx.core.graphics.ColorUtils.blendARGB(seed,0xff000000.toInt(),.32f)
    p.shader=android.graphics.LinearGradient(0f,0f,0f,1920f,base,androidx.core.graphics.ColorUtils.blendARGB(base,0xff000000.toInt(),.58f),android.graphics.Shader.TileMode.CLAMP)
    canvas.drawPaint(p)
    p.shader=null
    cover?.let {
        val tiny = Bitmap.createScaledBitmap(it, 5, 7, true)
        p.alpha=185
        canvas.drawBitmap(tiny,null,RectF(-200f,-220f,1280f,2140f),p)
        p.alpha=255
        canvas.drawColor(0x51000000)
    }
    val song=lines.isEmpty()
    val w=if(song) 604f else 780f
    fun layout(size:Float):StaticLayout {
        p.textSize=size
        p.typeface=heavy
        return StaticLayout.Builder.obtain(lines,0,lines.length,p,(w-100).toInt()).setIncludePad(false).build()
    }
    var quote=layout(57f)
    while(quote.height>940 && p.textSize>20) quote=layout(p.textSize-2)
    val h=if(song) 756f else quote.height+310f
    canvas.translate((1080-w)/2,(1920-h)/2)
    p.color=if(song) -1 else 0x39ffffff
    p.setShadowLayer(55f,0f,20f,0x44000000)
    canvas.drawRoundRect(0f,0f,w,h,40f,40f,p)
    p.clearShadowLayer()
    if(!song) {
        p.color=-1
        canvas.save()
        canvas.translate(50f,50f)
        quote.draw(canvas)
        canvas.restore()
        p.color=0x19ffffff
        canvas.save()
        canvas.clipPath(android.graphics.Path().apply { addRoundRect(RectF(0f,0f,w,h),40f,40f,android.graphics.Path.Direction.CW) })
        canvas.drawRect(0f,h-200,w,h,p)
        canvas.restore()
    }
    val side=if(song) 524f else 120f
    val y=if(song) 40f else h-160f
    val r=RectF(40f,y,40+side,y+side)
    if(song){ p.color=-1;p.setShadowLayer(28f,0f,8f,0x48000000);canvas.drawRoundRect(r,18f,18f,p);p.clearShadowLayer() }
    canvas.save()
    canvas.clipPath(android.graphics.Path().apply { addRoundRect(r,16f,16f,android.graphics.Path.Direction.CW) })
    canvas.drawColor(base)
    cover?.let { canvas.drawBitmap(it,null,r,p.apply { alpha=255 }) }
    canvas.restore()
    fun label(s:String,x:Float,y:Float,size:Float,bold:Boolean=false,white:Boolean=!song){
        p.color=if(white) -1 else 0xff171717.toInt()
        p.typeface=if(bold) heavy else regular
        p.textSize=size
        canvas.drawText(TextUtils.ellipsize(s,p,w-x-36,TextUtils.TruncateAt.END).toString(),x,y,p)
    }
    val x=if(song) 40f else 187f
    label(track.name,x,h-131,34f,true)
    label(track.artistLine,x,h-85,32f)
    val mark=if(song) 0xff66666a.toInt() else -1
    ctx.getDrawable(R.drawable.ic_launcher_monochrome)?.mutate()?.apply {
        setTint(mark)
        setBounds(x.toInt()-12,h.toInt()-76,x.toInt()+48,h.toInt()-16)
        draw(canvas)
    }
    p.color=mark
    p.textSize=29f
    p.typeface=regular
    canvas.drawText("Blank",x+44,h-36,p)
    if(credit) label("Lastwave Lyrics · clashgram.org",0f,h+54f,26f,white=true)
    return out
}
