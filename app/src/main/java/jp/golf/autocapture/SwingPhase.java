package jp.golf.autocapture;

/** Image-plane, torso-normalized motion heuristic. Not a 3D rotation estimator. */
final class SwingPhase {
 enum Phase { READY, BACKSWING, DOWNSWING, IMPACT, FOLLOW, FINISH, CANCEL }
 Phase phase=Phase.READY;
 float baseX,baseY,scale,baseSx,baseSy,baseHx,baseHy,peak,followPeak,previousLift;
 int moving,descending,quiet,returning;
 boolean started,bodyMoved;
 void reset(float x,float y,float s,float sx,float sy,float hx,float hy){
  phase=Phase.READY;baseX=x;baseY=y;scale=Math.max(25,s);baseSx=sx;baseSy=sy;baseHx=hx;baseHy=hy;
  peak=followPeak=previousLift=0;moving=descending=quiet=returning=0;started=bodyMoved=false;
 }
 Phase update(float x,float y,float sx,float sy,float hx,float hy,float wristSpeed,float bodySpeed,float threshold){
  float lift=(baseY-y)/scale, displacement=(float)Math.hypot(x-baseX,y-baseY)/scale;
  float bodyShift=(float)(Math.hypot(sx-baseSx,sy-baseSy)+Math.hypot(hx-baseHx,hy-baseHy))/(2*scale);
  float delta=lift-previousLift; previousLift=lift;
  if(bodyShift>.075f||bodySpeed>.23f)bodyMoved=true;
  switch(phase){
   case READY:
    moving=(lift>threshold*.45f && displacement>threshold*.65f && wristSpeed>.30f)?moving+1:0;
    if(moving>=2){phase=Phase.BACKSWING;started=true;peak=lift;}
    break;
   case BACKSWING:
    peak=Math.max(peak,lift);
    if(peak>.60f && peak-lift>.16f && delta<-.035f && wristSpeed>.25f){phase=Phase.DOWNSWING;}
    else if(peak<.60f && displacement<.25f && wristSpeed<.35f){if(++returning>=4)phase=Phase.CANCEL;}else returning=0;
    break;
   case DOWNSWING:
    // Low-hand passage is an impact proxy, not actual ball contact.
    if(lift<.40f && peak-lift>.42f){phase=Phase.IMPACT;followPeak=lift;}
    break;
   case IMPACT:
    followPeak=Math.max(followPeak,lift);
    if(lift>.48f && (delta>.025f || wristSpeed>.30f)){phase=Phase.FOLLOW;quiet=returning=0;}
    break;
   case FOLLOW:
    followPeak=Math.max(followPeak,lift);
    // A confirmed follow-through may end high, low, or with immediate club lowering.
    if(wristSpeed<.85f && Math.abs(delta)<.10f){if(++quiet>=4)phase=Phase.FINISH;}else quiet=0;
    if(followPeak-lift>.28f && delta<-.025f){if(++returning>=2)phase=Phase.FINISH;}else returning=0;
    break;
   default: break;
  }
  return phase;
 }
 void trackingLost(){moving=quiet=returning=0;}
}
