package jp.golf.autocapture;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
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

public class MainActivity extends ComponentActivity {
 enum State { WAIT, STARTING, READY, SWING, FINISHING, SAVING }
 State state=State.WAIT;
 PreviewView preview; TextView status,count; Button toggle,play; Spinner sound,direction,hand,tail; CheckBox autoPlay; SeekBar sensitivity; VideoView replay;
 ProcessCameraProvider provider; VideoCapture<Recorder> video; Recording recording;
 PoseDetector detector; ExecutorService analysis=Executors.newSingleThreadExecutor(), io=Executors.newSingleThreadExecutor();
 Handler handler=new Handler(Looper.getMainLooper()); ToneGenerator tone; TextToSpeech tts; boolean voiceReady,active,front,busy,keep; int saved;
 long stableSince,recordStart,swingStart,previousTime; float lastX,lastY,lastSx,lastSy,lastHx,lastHy; final SwingPhase phases=new SwingPhase(); File temp; Uri latest; String captureLabel;
 @Override public void onCreate(Bundle b){super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); tone=new ToneGenerator(AudioManager.STREAM_MUSIC,75); tts=new TextToSpeech(this,s->{if(s==TextToSpeech.SUCCESS){tts.setLanguage(Locale.JAPAN);voiceReady=true;}});
 detector=PoseDetection.getClient(new PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build());
 LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(12,12,12,12);root.setBackgroundColor(0xff14181d);
 TextView title=new TextView(this);title.setText("Golf Auto Capture  1.0.4");title.setTextSize(22);root.addView(title);
 preview=new PreviewView(this);preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 status=new TextView(this);status.setTextSize(21);status.setGravity(Gravity.CENTER);root.addView(status); count=new TextView(this);root.addView(count);count.setText("保存済み 0 本");
 LinearLayout row=new LinearLayout(this);direction=spinner("正面","後方");hand=spinner("右打ち","左打ち");sound=spinner("効果音","音声案内","両方","無音");row.addView(direction,new LinearLayout.LayoutParams(0,-2,1));row.addView(hand,new LinearLayout.LayoutParams(0,-2,1));row.addView(sound,new LinearLayout.LayoutParams(0,-2,1));root.addView(row);
 TextView sens=new TextView(this);sens.setText("検出感度（右ほど敏感）");root.addView(sens);sensitivity=new SeekBar(this);sensitivity.setMax(100);sensitivity.setProgress(50);root.addView(sensitivity);
 LinearLayout tailRow=new LinearLayout(this);TextView tailLabel=new TextView(this);tailLabel.setText("フィニッシュ後の余裕");tailRow.addView(tailLabel,new LinearLayout.LayoutParams(0,-2,1));tail=spinner("0.2秒","0.5秒","0.7秒");tail.setSelection(1);tailRow.addView(tail,new LinearLayout.LayoutParams(0,-2,1));root.addView(tailRow);
 autoPlay=new CheckBox(this);autoPlay.setText("撮影後に自動再生（戻ると撮影再開）");root.addView(autoPlay);
 toggle=new Button(this);toggle.setText("自動撮影開始");root.addView(toggle);toggle.setOnClickListener(v->{if(active)stopSession();else{if(video==null||busy)return;active=true;stableSince=0;previousTime=0;toggle.setText("自動撮影停止");show("アドレスを取ってください",0xffeeeeee);}});
 LinearLayout buttons=new LinearLayout(this);Button camera=new Button(this);camera.setText("カメラ切替");buttons.addView(camera,new LinearLayout.LayoutParams(0,-2,1));camera.setOnClickListener(v->{if(!active&&!busy){front=!front;bind();}});play=new Button(this);play.setText("最新動画を再生");play.setEnabled(false);buttons.addView(play,new LinearLayout.LayoutParams(0,-2,1));play.setOnClickListener(v->{if(!busy)openReplay();});root.addView(buttons);setContentView(root);show("撮影開始を押してください",Color.WHITE);
 if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);else init(); }
 Spinner spinner(String... items){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);return s;}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)init();else show("カメラ権限が必要です",Color.RED);}
 void init(){var f=ProcessCameraProvider.getInstance(this);f.addListener(()->{try{provider=f.get();bind();}catch(Exception e){show("カメラ初期化失敗",Color.RED);}},ContextCompat.getMainExecutor(this));}
 void bind(){if(provider==null)return;try{provider.unbindAll(); Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider()); Recorder rec=new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD,FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))).build(); video=VideoCapture.withOutput(rec); ImageAnalysis a=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build(); a.setAnalyzer(analysis,this::analyze);provider.bindToLifecycle(this,front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA,p,video,a);}catch(Exception e){video=null;show("カメラ構成に対応していません",Color.RED);}}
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
 if(state==State.WAIT){if(address&&AddressGate.stable(speed,sensitivity.getProgress())){if(stableSince==0)stableSince=now;show("アドレス認識：準備中…",0xff64df90);if(now-stableSince>=1000){phases.reset(wx,wy,scale,sx,sy,hx,hy);startRecording();}}else{stableSince=0;show(address?"アドレス認識：両手を安定させてください":"アドレス待ち：両手を肩より下に",Color.WHITE);}return;}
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
 void startRecording(){if(video==null||busy)return;captureLabel=(direction.getSelectedItemPosition()==0?"FaceOn":"DownLine")+"_"+(hand.getSelectedItemPosition()==0?"RH":"LH");state=State.STARTING;show("録画開始処理中…",Color.WHITE);busy=true;keep=false;temp=new File(getCacheDir(),"capture_"+System.currentTimeMillis()+".mp4");try{recording=video.getOutput().prepareRecording(this,new FileOutputOptions.Builder(temp).build()).start(ContextCompat.getMainExecutor(this),event->{if(event instanceof VideoRecordEvent.Start){recordStart=SystemClock.elapsedRealtime();if(!active||state==State.SAVING){return;}state=State.READY;show("準備完了　スイングしてください",0xff64df90);signal(false);long token=recordStart;handler.postDelayed(()->{if(state==State.READY&&recordStart==token)finish(false);},15000);}else if(event instanceof VideoRecordEvent.Finalize){boolean ok=keep&&!((VideoRecordEvent.Finalize)event).hasError();File source=temp;long trim=Math.max(0,swingStart-recordStart-2000);recording=null;if(ok){io.execute(()->save(source,trim));}else{source.delete();reset();}}});}catch(Exception e){temp.delete();reset();show("録画開始失敗",Color.RED);}}
 void finish(boolean save){if(state==State.SAVING)return;keep=save;state=State.SAVING;show(save?"保存中…":"次の撮影を準備中…",Color.WHITE);if(recording!=null)recording.stop();else reset();}
 void save(File source,long trim){File out=new File(getCacheDir(),"trim_"+System.currentTimeMillis()+".mp4");Uri uri=null;try{trim(source,out,trim*1000);ContentValues cv=new ContentValues();cv.put(MediaStore.Video.Media.DISPLAY_NAME,"Golf_"+captureLabel+"_"+System.currentTimeMillis()+".mp4");cv.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");if(Build.VERSION.SDK_INT>=29){cv.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/GolfAutoCapture");cv.put(MediaStore.Video.Media.IS_PENDING,1);}uri=getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,cv);if(uri==null)throw new IOException();try(InputStream in=new FileInputStream(out);OutputStream os=getContentResolver().openOutputStream(uri)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)os.write(buf,0,n);}if(Build.VERSION.SDK_INT>=29){cv.clear();cv.put(MediaStore.Video.Media.IS_PENDING,0);getContentResolver().update(uri,cv,null,null);}Uri result=uri;handler.post(()->{latest=result;saved++;count.setText("保存済み "+saved+" 本");play.setEnabled(true);signal(true);reset();if(autoPlay.isChecked()&&active)openReplay();});}catch(Exception e){if(uri!=null)getContentResolver().delete(uri,null,null);handler.post(()->{reset();show("保存失敗",Color.RED);});}finally{source.delete();out.delete();}}
 void trim(File src,File dst,long start)throws IOException{MediaExtractor ex=new MediaExtractor();MediaMuxer mux=null;boolean started=false;try{ex.setDataSource(src.getAbsolutePath());int track=-1;MediaFormat format=null;for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);if(f.getString(MediaFormat.KEY_MIME).startsWith("video/")){track=i;format=f;break;}}if(track<0)throw new IOException("video missing");ex.selectTrack(track);ex.seekTo(start,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);mux=new MediaMuxer(dst.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);MediaMetadataRetriever meta=new MediaMetadataRetriever();try{meta.setDataSource(src.getAbsolutePath());String r=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);if(r!=null)mux.setOrientationHint(Integer.parseInt(r));}finally{meta.release();}int target=mux.addTrack(format);mux.start();started=true;ByteBuffer b=ByteBuffer.allocate(8*1024*1024);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long first=ex.getSampleTime();while(true){b.clear();int n=ex.readSampleData(b,0);if(n<0)break;info.set(0,n,ex.getSampleTime()-first,(ex.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);mux.writeSampleData(target,b,info);ex.advance();}}finally{ex.release();if(mux!=null){try{if(started)mux.stop();}finally{mux.release();}}}}
 void reset(){busy=false;state=State.WAIT;stableSince=0;previousTime=0;show(active?"次のアドレスを取ってください":"撮影開始を押してください",Color.WHITE);}
 void stopSession(){active=false;toggle.setText("自動撮影開始");if(recording!=null&&state!=State.SAVING)finish(false);else if(!busy)reset();}
 void signal(boolean done){int m=sound.getSelectedItemPosition();if(m==0||m==2){tone.startTone(done?ToneGenerator.TONE_PROP_ACK:ToneGenerator.TONE_PROP_BEEP,done?220:120);}if((m==1||m==2)&&voiceReady)tts.speak(done?"撮影完了":"準備完了",TextToSpeech.QUEUE_FLUSH,null,"notice");}
 void show(String s,int c){status.setText(s);status.setTextColor(c);}
 void openReplay(){if(latest==null)return;boolean resume=active;stopSession();VideoView v=new VideoView(this);v.setVideoURI(latest);MediaController ctl=new MediaController(this);ctl.setAnchorView(v);v.setMediaController(ctl);android.app.Dialog d=new android.app.Dialog(this);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.addView(v,new LinearLayout.LayoutParams(-1,0,1));Button close=new Button(this);close.setText("撮影画面に戻る");l.addView(close);close.setOnClickListener(w->d.dismiss());d.setContentView(l);d.setOnDismissListener(w->{v.stopPlayback();if(resume){active=true;toggle.setText("自動撮影停止");reset();}});d.show();d.getWindow().setLayout(-1,-1);v.start();}
 @Override protected void onStop(){super.onStop();stopSession();}
 @Override protected void onDestroy(){super.onDestroy();detector.close();analysis.shutdown();io.shutdown();tone.release();tts.shutdown();}
}
