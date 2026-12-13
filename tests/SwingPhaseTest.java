package jp.golf.autocapture;
public class SwingPhaseTest {
 static SwingPhase s=new SwingPhase();
 static SwingPhase.Phase feed(float lift,float speed,float body){return s.update(0,100-100*lift,body*10,0,0,100,speed,body,.45f);}
 static void eq(SwingPhase.Phase p){if(s.phase!=p)throw new AssertionError("expected "+p+" got "+s.phase);}
 static void reset(){s.reset(0,100,100,0,0,0,100);}
 public static void main(String[] args){
  reset();for(int i=0;i<50;i++)feed(.05f,.1f,0);eq(SwingPhase.Phase.READY);
  feed(.35f,1,1);feed(.7f,1,1);eq(SwingPhase.Phase.BACKSWING);
  feed(1.5f,1,1);for(int i=0;i<100;i++)feed(1.5f,0,0);eq(SwingPhase.Phase.BACKSWING);
  feed(1.2f,1,1);eq(SwingPhase.Phase.DOWNSWING);feed(.1f,1,1);eq(SwingPhase.Phase.IMPACT);
  feed(.9f,1,1);eq(SwingPhase.Phase.FOLLOW);feed(1.3f,1,1);feed(1.3f,0,0);eq(SwingPhase.Phase.FOLLOW);s.trackingLost();feed(1.3f,0,0);eq(SwingPhase.Phase.FOLLOW);feed(1.3f,0,0);eq(SwingPhase.Phase.FINISH);
  reset();feed(.32f,1,1);feed(.4f,1,1);for(int i=0;i<4;i++)feed(.05f,.1f,0);eq(SwingPhase.Phase.CANCEL);
  reset();feed(.35f,1,1);feed(.7f,1,1);feed(1.5f,1,1);feed(1.2f,1,1);feed(.1f,1,1);feed(.55f,1,1);eq(SwingPhase.Phase.FOLLOW);
  for(int i=0;i<4;i++)feed(.55f,.6f,.8f);eq(SwingPhase.Phase.FINISH);
  reset();feed(.35f,1,1);feed(.7f,1,1);feed(1.5f,1,1);feed(1.2f,1,1);feed(.1f,1,1);feed(.9f,1,1);feed(1.3f,1,1);feed(.95f,1,1);feed(.65f,1,1);eq(SwingPhase.Phase.FINISH);
  // P9 (hands passing shoulder height while still moving) must not end the swing.
  reset();feed(.35f,1,1);feed(.7f,1,1);feed(1.5f,1,1);feed(1.2f,1,1);feed(.1f,1,1);feed(.9f,2,1);feed(1.1f,2,1);feed(1.3f,2,1);eq(SwingPhase.Phase.FOLLOW);feed(1.32f,.2f,0);feed(1.32f,.2f,0);eq(SwingPhase.Phase.FINISH);
  System.out.println("PASS: waggle, top pause, full swing, tracking gap, aborted takeaway, P10 finish");
 }
}
