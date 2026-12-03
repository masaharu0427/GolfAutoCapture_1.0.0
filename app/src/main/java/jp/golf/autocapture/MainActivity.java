package jp.golf.autocapture;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.util.Range;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.*;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.*;

@android.annotation.SuppressLint("UnsafeOptInUsageError")
public class MainActivity extends ComponentActivity {
 enum State { WAIT, STARTING, READY, SWING, FINISHING, SAVING }
 State state=State.WAIT;
 Spinner fps; TextView fpsStatus; int boundFps=0, generation=0; boolean snapshotBusy; volatile boolean destroyed;
 PreviewView preview; TextView status,count; Button toggle,play,trace; Spinner sound,direction,hand,tail,hold,speed; volatile boolean slowSave; CheckBox autoPlay; SeekBar sensitivity; VideoView replay;
 ProcessCameraProvider provider; VideoCapture<Recorder> video; Recording recording;
 PoseDetector detector; ExecutorService analysis=Executors.newSingleThreadExecutor(), io=Executors.newSingleThreadExecutor();
 Handler handler=new Handler(Looper.getMainLooper()); ToneGenerator tone; TextToSpeech tts; boolean voiceReady,active,front,busy,keep; int saved;
 static final long[] HOLD_MS={300,500,800,1000};
 long stableSince,recordStart,swingStart,previousTime; float lastX,lastY,lastSx,lastSy,lastHx,lastHy; final SwingPhase phases=new SwingPhase(); File temp; Uri latest; String captureLabel;
 @Override public void onCreate(Bundle b){super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); tone=new ToneGenerator(AudioManager.STREAM_MUSIC,75); tts=new TextToSpeech(this,s->{if(s==TextToSpeech.SUCCESS){tts.setLanguage(Locale.JAPAN);voiceReady=true;}});
 detector=PoseDetection.getClient(new PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build());
 LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(12,12,12,12);root.setBackgroundColor(0xff14181d);
 TextView title=new TextView(this);title.setText("Golf Auto Capture  1.0.9");title.setTextSize(22);root.addView(title);
 preview=new PreviewView(this);preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 status=new TextView(this);status.setTextSize(21);status.setGravity(Gravity.CENTER);root.addView(status); count=new TextView(this);root.addView(count);count.setText("保存済み 0 本");
 LinearLayout row=new LinearLayout(this);direction=spinner("正面","後方");hand=spinner("右打ち","左打ち");sound=spinner("効果音","音声案内","両方","無音");row.addView(direction,new LinearLayout.LayoutParams(0,-2,1));row.addView(hand,new LinearLayout.LayoutParams(0,-2,1));row.addView(sound,new LinearLayout.LayoutParams(0,-2,1));root.addView(row);
 TextView sens=new TextView(this);sens.setText("検出感度（右ほど敏感）");root.addView(sens);sensitivity=new SeekBar(this);sensitivity.setMax(100);sensitivity.setProgress(50);root.addView(sensitivity);
 LinearLayout tailRow=new LinearLayout(this);TextView tailLabel=new TextView(this);tailLabel.setText("フィニッシュ後の余裕");tailRow.addView(tailLabel,new LinearLayout.LayoutParams(0,-2,1));tail=spinner("0.2秒","0.5秒","0.7秒");tail.setSelection(1);tailRow.addView(tail,new LinearLayout.LayoutParams(0,-2,1));root.addView(tailRow);LinearLayout holdRow=new LinearLayout(this);TextView holdLabel=new TextView(this);holdLabel.setText("アドレスの静止時間");holdRow.addView(holdLabel,new LinearLayout.LayoutParams(0,-2,1));hold=spinner("0.3秒","0.5秒","0.8秒","1.0秒");hold.setSelection(1);holdRow.addView(hold,new LinearLayout.LayoutParams(0,-2,1));root.addView(holdRow);
 LinearLayout fpsRow=new LinearLayout(this);TextView fpsLabel=new TextView(this);fpsLabel.setText("撮影速度");fpsRow.addView(fpsLabel,new LinearLayout.LayoutParams(0,-2,1));fps=spinner("30fps（従来）","60fps","120fps","240fps");fpsRow.addView(fps,new LinearLayout.LayoutParams(0,-2,1));root.addView(fpsRow);LinearLayout speedRow=new LinearLayout(this);TextView speedLabel=new TextView(this);speedLabel.setText("保存の速さ");speedRow.addView(speedLabel,new LinearLayout.LayoutParams(0,-2,1));speed=spinner("通常","トレース用スロー");speedRow.addView(speed,new LinearLayout.LayoutParams(0,-2,1));root.addView(speedRow);fpsStatus=new TextView(this);root.addView(fpsStatus);
 fps.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){} public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(provider!=null&&!active&&!busy&&new int[]{30,60,120,240}[pos]!=boundFps)bind();}});
 autoPlay=new CheckBox(this);autoPlay.setText("撮影後に自動再生（戻ると撮影再開）");root.addView(autoPlay);
 toggle=new Button(this);toggle.setText("自動撮影開始");root.addView(toggle);toggle.setOnClickListener(v->{if(active)stopSession();else{if(video==null||busy)return;active=true;fps.setEnabled(false);stableSince=0;previousTime=0;toggle.setText("自動撮影停止");show("アドレスを取ってください",0xffeeeeee);}});
 LinearLayout buttons=new LinearLayout(this);Button camera=new Button(this);camera.setText("カメラ切替");buttons.addView(camera,new LinearLayout.LayoutParams(0,-2,1));camera.setOnClickListener(v->{if(!active&&!busy){front=!front;bind();}});play=new Button(this);play.setText("最新動画を再生");play.setEnabled(false);buttons.addView(play,new LinearLayout.LayoutParams(0,-2,1));play.setOnClickListener(v->{if(!busy)openReplay();});trace=new Button(this);trace.setText("トレースで開く");trace.setEnabled(false);buttons.addView(trace,new LinearLayout.LayoutParams(0,-2,1));trace.setOnClickListener(v->{if(!busy)openTrace();});root.addView(buttons);setContentView(root);show("撮影開始を押してください",Color.WHITE);
 if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);else init(); }
 Spinner spinner(String... items){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);return s;}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)init();else show("カメラ権限が必要です",Color.RED);}
 void init(){var f=ProcessCameraProvider.getInstance(this);f.addListener(()->{try{provider=f.get();bind();}catch(Exception e){show("カメラ初期化失敗",Color.RED);}},ContextCompat.getMainExecutor(this));}
 void bind(){if(provider==null)return;int requested=new int[]{30,60,120,240}[fps.getSelectedItemPosition()];generation++;video=null;boundFps=0;try{provider.unbindAll();
 CameraSelector selector=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
 preview.setImplementationMode(requested==30?PreviewView.ImplementationMode.PERFORMANCE:PreviewView.ImplementationMode.COMPATIBLE);
 Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider());
 Recorder rec=requested>=120?new Recorder.Builder().build():new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD,FallbackStrategy.higherQualityOrLowerThan(Quality.HD))).build();
 VideoCapture<Recorder> candidate=VideoCapture.withOutput(rec);
 if(requested==30){ImageAnalysis a=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();a.setAnalyzer(analysis,this::analyze);provider.bindToLifecycle(this,selector,p,candidate,a);}
 else {CameraInfo info=provider.getCameraInfo(selector);Range<Integer> fixed=new Range<>(requested,requested);
 if(requested>=120){if(Recorder.getHighSpeedVideoCapabilities(info)==null)throw new IllegalArgumentException("high speed unsupported");HighSpeedVideoSessionConfig.Builder b=null;try{if(Recorder.getHighSpeedVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR).contains(Quality.HD)){VideoCapture<Recorder> hd=VideoCapture.withOutput(new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build());HighSpeedVideoSessionConfig.Builder hb=new HighSpeedVideoSessionConfig.Builder(hd).setPreview(p).setSlowMotionEnabled(false);if(info.getSupportedFrameRateRanges(hb.build()).contains(fixed)){b=hb;candidate=hd;}}}catch(RuntimeException noHd){b=null;}if(b==null){b=new HighSpeedVideoSessionConfig.Builder(candidate).setPreview(p).setSlowMotionEnabled(false);if(!info.getSupportedFrameRateRanges(b.build()).contains(fixed))throw new IllegalArgumentException("fps unsupported");}provider.bindToLifecycle(this,selector,b.setFrameRateRange(fixed).build());}
 else {SessionConfig.Builder b=new SessionConfig.Builder(java.util.Arrays.asList(p,candidate));if(!info.getSupportedFrameRateRanges(b.build()).contains(fixed))throw new IllegalArgumentException("fps unsupported");provider.bindToLifecycle(this,selector,b.setFrameRateRange(fixed).build());}}
 video=candidate;boundFps=requested;fpsStatus.setText(requested==30?"従来撮影モード（端末自動）":requested+"fps 設定済み（保存時に実測確認）");show("撮影開始を押してください",Color.WHITE);if(requested!=30)pollPreview(generation);
 }catch(Exception e){provider.unbindAll();video=null;boundFps=0;fpsStatus.setText(requested+"fps：このカメラ構成では使用できません。別の速度を選択してください");show("撮影速度を変更してください",Color.RED);}}
 void pollPreview(int gen){handler.postDelayed(()->{if(destroyed||generation!=gen||boundFps==30||boundFps==0)return;pollPreview(gen);if(!active||snapshotBusy||state==State.SAVING||state==State.STARTING||state==State.FINISHING||preview.getPreviewStreamState().getValue()!=PreviewView.StreamState.STREAMING)return;
 Bitmap raw=preview.getBitmap();if(raw==null)return;int w=raw.getWidth(),h=raw.getHeight();float ratio=Math.min(1f,640f/Math.max(w,h));Bitmap image=Bitmap.createScaledBitmap(raw,Math.max(1,Math.round(w*ratio)),Math.max(1,Math.round(h*ratio)),true);if(image!=raw)raw.recycle();snapshotBusy=true;
 try{detector.process(InputImage.fromBitmap(image,0)).addOnSuccessListener(result->{if(generation==gen&&!destroyed)pose(result);}).addOnFailureListener(e->{if(active&&state==State.WAIT)show("AI骨格検出エラー",Color.RED);}).addOnCompleteListener(t->{image.recycle();snapshotBusy=false;});}catch(Exception e){image.recycle();snapshotBusy=false;}
 },66);}
 @androidx.camera.core.ExperimentalGetImage void analyze(ImageProxy frame){if(frame.getImage()==null){frame.close();return;}try{detector.process(InputImage.fromMediaImage(frame.getImage(),frame.getImageInfo().getRotationDegrees())).addOnSuccessListener(this::pose).addOnFailureListener(e->{if(active&&state==State.WAIT)show("AI骨格検出エラー",Color.RED);}).addOnCompleteListener(t->frame.close());}catch(Exception e){frame.close();}}
 PoseLandmark lm(Pose p,int id){return p.getPoseLandmark(id);}
 boolean valid(PoseLandmark... a){for(PoseLandmark l:a)if(l==null||l.getInFrameLikelihood()<.5f)return false;return true;}
 float x(PoseLandmark l){return l.getPosition().x;} float y(PoseLandmark l){return l.getPosition().y;}
 void pose(Pose p){
 if(!active||state==State.SAVING||state==State.STARTING||state==State.FINISHING)return;
 long now=SystemClock.elapsedRealtime();PoseLandmark ls=lm(p,11),rs=lm(p,12),lw=lm(p,15),rw=lm(p,16),lh=lm(p,23),rh=lm(p,24),la=lm(p,27),ra=lm(p,28);
 if(!valid(ls,rs,lw,rw,lh,rh)){stableSince=0;previousTime=0;phases.trackingLost();if(state==State.WAIT)show("骨格検出待ち：肩・腰・両手を画面内に",Color.WHITE);return;}
 float sx=(x(ls)+x(rs))/2,sy=(y(ls)+y(rs))/2,hx=(x(lh)+x(rh))/2,hy=(y(lh)+y(rh))/2,wx=(x(lw)+x(rw))/2,wy=(y(lw)+y(rw))/2;
 float scale=Math.max(25,(float)Math.hypot(sx-hx,sy-hy));float dt=Math.max(50,now-previousTime);
 boolean fresh=previousTime!=0&&dt<700;
 float speed=fresh?(float)Math.hypot(wx-lastX,wy-lastY)/scale*1000/dt:1;
 float bodySpeed=fresh?(float)(Math.hypot(sx-lastSx,sy-lastSy)+Math.hypot(hx-lastHx,hy-lastHy))/(2*scale)*1000/dt:1;
 lastX=wx;lastY=wy;lastSx=sx;lastSy=sy;lastHx=hx;lastHy=hy;previousTime=now;
 if(!fresh){stableSince=0;phases.trackingLost();return;}
 boolean address=AddressGate.posture((wy-sy)/scale,(float)Math.hypot(x(lw)-x(rw),y(lw)-y(rw))/scale,!valid(la,ra)||wy<Math.max(y(la),y(ra)),sensitivity.getProgress());
 float threshold=.65f-sensitivity.getProgress()*.004f;
 if(state==State.WAIT){if(address&&AddressGate.stable(speed,sensitivity.getProgress())){if(stableSince==0)stableSince=now;show("アドレス認識：準備中…",0xff64df90);if(now-stableSince>=HOLD_MS[hold.getSelectedItemPosition()]){phases.reset(wx,wy,scale,sx,sy,hx,hy);startRecording();}}else{stableSince=0;show(address?"アドレス認識：両手を安定させてください":"アドレス待ち：両手を肩より下に",Color.WHITE);}return;}
 SwingPhase.Phase before=phases.phase;
 SwingPhase.Phase phase=phases.update(wx,wy,sx,sy,hx,hy,speed,bodySpeed,threshold);
 if(phase==before)return;
 switch(phase){
 case BACKSWING: swingStart=now;state=State.SWING;show("バックスイング検出",0xffff6262);long token=swingStart;
 handler.postDelayed(()->{if(state==State.SWING&&swingStart==token){if(phases.phase==SwingPhase.Phase.FOLLOW){finish(true);show("終了判定未完了：予備保存中…",Color.WHITE);}else{finish(false);show("動作判定未完了：再撮影してください",Color.RED);}}},20000);break;
 case DOWNSWING:show("切り返し・ダウンスイング",0xffff6262);break;
 case IMPACT:show("インパクト付近通過",0xffff6262);break;
 case FOLLOW:show("フォロースルー検出：フィニッシュ待ち",0xffff6262);break;
 case FINISH:state=State.FINISHING;show("フィニッシュ検出",0xff64df90);long endToken=swingStart;long delay=new long[]{200,500,700}[tail.getSelectedItemPosition()];handler.postDelayed(()->{if(state==State.FINISHING&&swingStart==endToken)finish(true);},delay);break;
 case CANCEL:finish(false);break;
 default:break;
 }
 }
 void startRecording(){if(video==null||busy)return;captureLabel=(direction.getSelectedItemPosition()==0?"FaceOn":"DownLine")+"_"+(hand.getSelectedItemPosition()==0?"RH":"LH");slowSave=speed.getSelectedItemPosition()==1;state=State.STARTING;show("録画開始処理中…",Color.WHITE);busy=true;keep=false;temp=new File(getCacheDir(),"capture_"+System.currentTimeMillis()+".mp4");try{recording=video.getOutput().prepareRecording(this,new FileOutputOptions.Builder(temp).build()).start(ContextCompat.getMainExecutor(this),event->{if(event instanceof VideoRecordEvent.Start){recordStart=SystemClock.elapsedRealtime();if(!active||state==State.SAVING){return;}state=State.READY;show("準備完了　スイングしてください",0xff64df90);signal(false);long token=recordStart;handler.postDelayed(()->{if(state==State.READY&&recordStart==token)finish(false);},15000);}else if(event instanceof VideoRecordEvent.Finalize){boolean ok=keep&&!((VideoRecordEvent.Finalize)event).hasError();File source=temp;long trim=Math.max(0,swingStart-recordStart-2000);recording=null;if(ok){io.execute(()->save(source,trim));}else{source.delete();reset();}}});}catch(Exception e){temp.delete();reset();show("録画開始失敗",Color.RED);}}
 void finish(boolean save){if(state==State.SAVING)return;keep=save;state=State.SAVING;show(save?"保存中…":"次の撮影を準備中…",Color.WHITE);if(recording!=null)recording.stop();else reset();}
 void save(File source,long trim){File out=new File(getCacheDir(),"trim_"+System.currentTimeMillis()+".mp4");Uri uri=null;try{double[] stats=videoStats(source);int factor=slowFactor(stats,trim*1000);trim(source,out,trim*1000,factor);final String measured=(factor>1?String.format(Locale.US,"%.0ffps撮影→%d倍スローで保存",stats[0],factor):measureFps(out))+(stats[2]>0?String.format(Locale.US,"  %.0f×%.0f",Math.min(stats[2],stats[3]),Math.max(stats[2],stats[3])):"");ContentValues cv=new ContentValues();cv.put(MediaStore.Video.Media.DISPLAY_NAME,"Golf_"+captureLabel+(factor>1?"_slow"+factor+"x":"")+"_"+System.currentTimeMillis()+".mp4");cv.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");if(Build.VERSION.SDK_INT>=29){cv.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/GolfAutoCapture");cv.put(MediaStore.Video.Media.IS_PENDING,1);}uri=getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,cv);if(uri==null)throw new IOException();try(InputStream in=new FileInputStream(out);OutputStream os=getContentResolver().openOutputStream(uri)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)os.write(buf,0,n);}if(Build.VERSION.SDK_INT>=29){cv.clear();cv.put(MediaStore.Video.Media.IS_PENDING,0);getContentResolver().update(uri,cv,null,null);}Uri result=uri;handler.post(()->{latest=result;saved++;count.setText("保存済み "+saved+" 本");fpsStatus.setText("最新動画："+measured);play.setEnabled(true);trace.setEnabled(true);signal(true);reset();if(autoPlay.isChecked()&&active)openReplay();});}catch(Exception e){if(uri!=null)getContentResolver().delete(uri,null,null);handler.post(()->{reset();show("保存失敗",Color.RED);});}finally{source.delete();out.delete();}}
 String measureFps(File f){MediaExtractor ex=new MediaExtractor();try{ex.setDataSource(f.getAbsolutePath());for(int i=0;i<ex.getTrackCount();i++){MediaFormat format=ex.getTrackFormat(i);if(!format.getString(MediaFormat.KEY_MIME).startsWith("video/"))continue;ex.selectTrack(i);long min=Long.MAX_VALUE,max=Long.MIN_VALUE,n=0;while(ex.getSampleTime()>=0){long t=ex.getSampleTime();min=Math.min(min,t);max=Math.max(max,t);n++;if(!ex.advance())break;}if(n>1&&max>min)return String.format(Locale.US,"%.1f fps（平均）",(n-1)*1000000.0/(max-min));}}catch(Exception ignored){}finally{ex.release();}return "fps確認不可";}
 /** {real fps, duration in microseconds} of the recording's video track, or {0,0} when unknown. */
 double[] videoStats(File f){MediaExtractor ex=new MediaExtractor();try{ex.setDataSource(f.getAbsolutePath());for(int i=0;i<ex.getTrackCount();i++){MediaFormat format=ex.getTrackFormat(i);if(!format.getString(MediaFormat.KEY_MIME).startsWith("video/"))continue;ex.selectTrack(i);long min=Long.MAX_VALUE,max=Long.MIN_VALUE,n=0;while(ex.getSampleTime()>=0){long t=ex.getSampleTime();min=Math.min(min,t);max=Math.max(max,t);n++;if(!ex.advance())break;}if(n>1&&max>min)return new double[]{(n-1)*1000000.0/(max-min),max-min,format.getInteger(MediaFormat.KEY_WIDTH),format.getInteger(MediaFormat.KEY_HEIGHT)};}}catch(Exception ignored){}finally{ex.release();}return new double[]{0,0,0,0};}
 /** Trace slow: stretch time so the file plays at about 30fps, like the Pixel camera's slow motion. SwingTrace reads at most 60 frames per file second, so this lets it use every captured frame. */
 int slowFactor(double[] stats,long startUs){if(!slowSave||stats[0]<45)return 1;int factor=(int)Math.round(stats[0]/30);double keptUs=Math.max(1,stats[1]-startUs);while(factor>1&&keptUs*factor>55_000_000L)factor--;return Math.max(1,factor);}
 void trim(File src,File dst,long start,int factor)throws IOException{MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;boolean started=false;try{ex.setDataSource(src.getAbsolutePath());int track=-1;MediaFormat format=null;for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);if(f.getString(MediaFormat.KEY_MIME).startsWith("video/")){track=i;format=f;break;}}if(track<0)throw new IOException("video missing");ex.selectTrack(track);ex.seekTo(start,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);mux=new MediaMuxer(dst.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);MediaMetadataRetriever meta=new MediaMetadataRetriever();try{meta.setDataSource(src.getAbsolutePath());String r=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);if(r!=null)mux.setOrientationHint(Integer.parseInt(r));}finally{meta.release();}int target=mux.addTrack(format);mux.start();started=true;ByteBuffer b=ByteBuffer.allocate(8*1024*1024);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long first=ex.getSampleTime();while(true){b.clear();int n=ex.readSampleData(b,0);if(n<0)break;info.set(0,n,(ex.getSampleTime()-first)*factor,(ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);mux.writeSampleData(target,b,info);ex.advance();}}finally{ex.release();if(mux!=null){try{if(started)mux.stop();}finally{mux.release();}}}}
 void reset(){busy=false;fps.setEnabled(!active);state=State.WAIT;stableSince=0;previousTime=0;show(active?"次のアドレスを取ってください":"撮影開始を押してください",Color.WHITE);}
 void stopSession(){active=false;fps.setEnabled(!busy);toggle.setText("自動撮影開始");if(recording!=null&&state!=State.SAVING)finish(false);else if(!busy)reset();}
 void signal(boolean done){int m=sound.getSelectedItemPosition();if(m==0||m==2){tone.startTone(done?ToneGenerator.TONE_PROP_ACK:ToneGenerator.TONE_PROP_BEEP,done?220:120);}if((m==1||m==2)&&voiceReady)tts.speak(done?"撮影完了":"準備完了",TextToSpeech.QUEUE_FLUSH,null,"notice");}
 void show(String s,int c){status.setText(s);status.setTextColor(c);}
 static final String TRACE_PACKAGE="jp.golfswing.swingtrace.v1025";
 /** Hands the latest saved video to SwingTrace; nothing else is shared between the apps. */
 void openTrace(){if(latest==null)return;Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(latest,"video/mp4");i.setPackage(TRACE_PACKAGE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);try{stopSession();startActivity(i);}catch(ActivityNotFoundException e){show("SwingTrace（1.0.28以降）が見つかりません",Color.RED);}}
 void openReplay(){if(latest==null)return;boolean resume=active;stopSession();VideoView v=new VideoView(this);v.setVideoURI(latest);MediaController ctl=new MediaController(this);ctl.setAnchorView(v);v.setMediaController(ctl);android.app.Dialog d=new android.app.Dialog(this);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.addView(v,new LinearLayout.LayoutParams(-1,0,1));Button close=new Button(this);close.setText("撮影画面に戻る");l.addView(close);close.setOnClickListener(w->d.dismiss());d.setContentView(l);d.setOnDismissListener(w->{v.stopPlayback();if(resume){active=true;fps.setEnabled(false);toggle.setText("自動撮影停止");reset();}});d.show();d.getWindow().setLayout(-1,-1);v.start();}
 @Override protected void onStop(){super.onStop();stopSession();}
 @Override protected void onDestroy(){super.onDestroy();destroyed=true;generation++;detector.close();analysis.shutdown();io.shutdown();tone.release();tts.shutdown();}
}
