package com.slideview.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.*;
import java.util.Base64;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String HOST="appassets.androidplatform.net", ROOT="https://"+HOST+"/";
    private WebView web;
    private FrameLayout frame;
    private ValueCallback<Uri[]> chooser;
    private Uri incoming;
    private volatile Uri pendingRead;
    private volatile String readToken="";
    private boolean ready=false;
    private OutputStream output;
    private String saveName,saveMime;
    private final Object saveLock=new Object();
    private boolean saving=false;
    private long written=0;
    private File temp;
    private View videoView;
    private WebChromeClient.CustomViewCallback videoCallback;
    private static final int PICK=20,SAVE=21;
    private boolean trusted(String url){
        try { Uri u=Uri.parse(url); return "https".equals(u.getScheme())&&HOST.equals(u.getHost())&&(u.getPort()==-1||u.getPort()==443); }catch(Exception e){return false;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        frame=new FrameLayout(this);
        web=new WebView(this);
        frame.addView(web,new FrameLayout.LayoutParams(-1,-1));
        setContentView(frame);
        frame.setOnApplyWindowInsetsListener((v,i)->{if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(a.left,a.top,a.right,a.bottom);}else v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        frame.requestApplyInsets();
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        web.addJavascriptInterface(new Bridge(),"SlideViewAndroid");
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame())return true;
                String u=r.getUrl().toString();
                if(trusted(u))return false;
                if("https".equals(r.getUrl().getScheme())||"http".equals(r.getUrl().getScheme()))try{startActivity(new Intent(Intent.ACTION_VIEW,r.getUrl()));}catch(Exception e){toast("Нет приложения для ссылки");}
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                Uri u=r.getUrl(); if(!trusted(u.toString()))return null;
                try{
                    String p=u.getPath();
                    if(p!=null&&p.equals("/incoming/"+readToken)&&pendingRead!=null){
                        InputStream in=getContentResolver().openInputStream(pendingRead);
                        if(in!=null)return new WebResourceResponse("application/octet-stream",null,in);
                    }
                    String asset=(p==null||p.equals("/"))?"index.html":p.substring(1);
                    String type;
                    switch(asset){case "index.html":type="text/html";break;case "video-worker.mjs":case "ai-worker.mjs":case "sw.js":type="application/javascript";break;case "icon.svg":type="image/svg+xml";break;case "manifest.webmanifest":type="application/manifest+json";break;default:
                        if(!asset.matches("vendor/(video/ffmpeg-core\\.(js|wasm)|jspdf\\.umd\\.min\\.js|ai/[A-Za-z0-9._-]+|models/Xenova/modnet/(config\\.json|preprocessor_config\\.json|onnx/model\\.onnx)|html2canvas\\.min\\.js|pdfjs/(pdf(\\.worker)?\\.min\\.mjs|cmaps/[A-Za-z0-9._-]+|standard_fonts/[A-Za-z0-9._-]+)|ocr/(tesseract\\.min\\.js|worker\\.min\\.js|core/[A-Za-z0-9._-]+|lang/(eng|rus)\\.traineddata\\.gz))"))return missing();
                        type=asset.endsWith(".mjs")||asset.endsWith(".js")?"application/javascript":asset.endsWith(".wasm")?"application/wasm":"application/octet-stream";
                    }
                    return new WebResourceResponse(type,"UTF-8",getAssets().open(asset));
                }catch(Exception e){return missing();}
            }
            @Override public void onPageFinished(WebView w,String url){if(trusted(url)){ready=true;deliver();}}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> cb,FileChooserParams params){
                if(chooser!=null)chooser.onReceiveValue(null);chooser=cb;
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,false);
                try{startActivityForResult(i,PICK);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;toast("Файловый менеджер недоступен");}
                return true;
            }
            @Override public void onShowCustomView(View view,CustomViewCallback cb){
                if(videoView!=null){cb.onCustomViewHidden();return;}
                videoView=view;videoCallback=cb;web.setVisibility(View.GONE);frame.addView(view,new FrameLayout.LayoutParams(-1,-1));
            }
            @Override public void onHideCustomView(){hideVideo();}
        });
        receive(getIntent());
        web.loadUrl(ROOT);
    }
    private WebResourceResponse missing(){return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
    private void hideVideo(){if(videoView!=null){frame.removeView(videoView);videoView=null;web.setVisibility(View.VISIBLE);if(videoCallback!=null)videoCallback.onCustomViewHidden();videoCallback=null;}}
    private void toast(String message){runOnUiThread(()->Toast.makeText(this,message,Toast.LENGTH_SHORT).show());}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);receive(i);deliver();}
    private void receive(Intent i){
        Uri u=null;if(Intent.ACTION_VIEW.equals(i.getAction()))u=i.getData();
        else if(Intent.ACTION_SEND.equals(i.getAction()))u=i.getParcelableExtra(Intent.EXTRA_STREAM);
        if(u!=null&&"content".equals(u.getScheme()))incoming=u;
    }
    private void deliver(){
        if(!ready||incoming==null)return;
        Uri u=incoming;incoming=null;
        String name="presentation.pptx";long size=-1;
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(c!=null&&c.moveToFirst()){if(!c.isNull(0))name=c.getString(0);if(!c.isNull(1))size=c.getLong(1);}
        }catch(Exception ignored){}
        if(size>100L*1024*1024){toast("Файл больше 100 МБ");return;}
        pendingRead=u;readToken=java.util.UUID.randomUUID().toString();
        web.evaluateJavascript("window.slideViewOpenAndroid && window.slideViewOpenAndroid("+JSONObject.quote(ROOT+"incoming/"+readToken)+","+JSONObject.quote(name)+")",null);
    }
    private class Bridge {
        @JavascriptInterface public void immersive(boolean enabled){runOnUiThread(()->{if(isFinishing())return;View decor=getWindow().getDecorView();if(android.os.Build.VERSION.SDK_INT>=30){android.view.WindowInsetsController c=getWindow().getInsetsController();if(c!=null){if(enabled){c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);c.hide(WindowInsets.Type.systemBars());}else c.show(WindowInsets.Type.systemBars());}}else decor.setSystemUiVisibility(enabled?(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY):0);frame.requestApplyInsets();});}

        @JavascriptInterface public boolean beginSave(String name,String mime){
            synchronized(saveLock){
                if(saving||name==null||name.length()>240||mime==null||mime.length()>100)return false;
                try{
                    temp=File.createTempFile("slideview-", ".tmp",getCacheDir());
                    output=new BufferedOutputStream(new FileOutputStream(temp));written=0;saveName=name.replaceAll("[/\\\\\\p{Cntrl}]","_");saveMime=mime;saving=true;return true;
                }catch(Exception e){cleanup();return false;}
            }
        }
        @JavascriptInterface public boolean writeChunk(String data){
            synchronized(saveLock){
                if(!saving||output==null||data==null||data.length()>500000)return false;
                try{byte[] bytes=Base64.getDecoder().decode(data);if(written+bytes.length>250L*1024*1024)throw new IOException("Too large");output.write(bytes);written+=bytes.length;return true;}catch(Exception e){cleanup();return false;}
            }
        }
        @JavascriptInterface public void finishSave(){
            synchronized(saveLock){if(!saving||output==null)return;try{output.close();output=null;}catch(Exception e){cleanup();saveResult(false,"Ошибка записи файла");return;}}
            runOnUiThread(()->{try{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(saveMime.isEmpty()?"application/octet-stream":saveMime);i.putExtra(Intent.EXTRA_TITLE,saveName);startActivityForResult(i,SAVE);}catch(Exception e){synchronized(saveLock){cleanup();}saveResult(false,"Не удалось открыть сохранение");}});
        }
        @JavascriptInterface public void abortSave(){synchronized(saveLock){cleanup();}}
        @JavascriptInterface public void openExternal(String url){runOnUiThread(()->{try{Uri u=Uri.parse(url);if("https".equals(u.getScheme())||"http".equals(u.getScheme()))startActivity(new Intent(Intent.ACTION_VIEW,u));}catch(Exception e){toast("Не удалось открыть ссылку");}});}
        @JavascriptInterface public void incomingDone(){pendingRead=null;}
    }
    private void saveResult(boolean ok,String message){runOnUiThread(()->{toast(message);if(web!=null&&!isFinishing())web.evaluateJavascript("window.slideViewSaveResult && window.slideViewSaveResult("+ok+","+JSONObject.quote(message)+")",null);});}
    private void cleanup(){try{if(output!=null)output.close();}catch(Exception ignored){}output=null;if(temp!=null)temp.delete();temp=null;saving=false;}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK){if(chooser!=null){chooser.onReceiveValue(result==RESULT_OK&&data!=null&&data.getData()!=null?new Uri[]{data.getData()}:null);chooser=null;}}
        if(request==SAVE){synchronized(saveLock){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&temp!=null){
                final Uri destination=data.getData();final File source=temp;
                new Thread(()->{boolean ok=false;try(InputStream in=new FileInputStream(source);OutputStream out=getContentResolver().openOutputStream(destination,"w")){if(out==null)throw new IOException();byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);ok=true;}catch(Exception ignored){}finally{synchronized(saveLock){cleanup();}saveResult(ok,ok?"Файл сохранён":"Ошибка сохранения");}}).start();
            }else{cleanup();saveResult(false,"Сохранение отменено");}
        }}
    }
    @Override public void onBackPressed(){if(videoView!=null){hideVideo();return;}web.evaluateJavascript("window.slideViewBackAndroid ? window.slideViewBackAndroid() : false",v->{if(!"true".equals(v))new AlertDialog.Builder(this).setMessage("Закрыть SlideView?").setPositiveButton("Закрыть",(d,w)->finish()).setNegativeButton("Отмена",null).show();});}
    @Override protected void onDestroy(){if(chooser!=null)chooser.onReceiveValue(null);synchronized(saveLock){cleanup();}web.removeJavascriptInterface("SlideViewAndroid");web.destroy();super.onDestroy();}
}