package jp.golf.autocapture;
public class AddressGateTest {
 public static void main(String[] args){
  if(!AddressGate.posture(.55f,.5f,true,50)||!AddressGate.stable(.5f,50))throw new AssertionError("address rejected");
  if(AddressGate.posture(-.2f,.5f,true,50)||AddressGate.posture(.55f,2f,true,50)||AddressGate.stable(2f,50))throw new AssertionError("invalid address accepted");
  System.out.println("PASS: address gate thresholds");
 }
}
