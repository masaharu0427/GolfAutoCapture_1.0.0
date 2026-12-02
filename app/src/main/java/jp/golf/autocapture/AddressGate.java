package jp.golf.autocapture;
/** Torso-normalized address screening; no mandatory ankle visibility or torso stillness. */
final class AddressGate {
 static boolean posture(float belowShoulder,float wristGap,boolean aboveAnkle,int sensitivity){
  float t=sensitivity/100f;
  return belowShoulder>.45f-.20f*t && wristGap<.85f+.45f*t && aboveAnkle;
 }
 static boolean stable(float wristSpeed,int sensitivity){return wristSpeed<.40f+.40f*sensitivity/100f;}
}
