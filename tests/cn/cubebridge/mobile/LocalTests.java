package cn.cubebridge.mobile;
public class LocalTests {
 public static void main(String[] args) {
  int steps=0;
  for(String tgt:new String[]{"gan","moyu","qiyi"}){
   Cube c=new Cube(); c.move(1,0);
   LocalCheck check=new LocalCheck(tgt);
   int n=0;
   for(int i=0;i<600;i++){
    if(i%157==0)check.seed(c,78);
    int f=(i*5)%6,t=i%3;
    c.move(f,t);check.verify(f,t,((i%157)/2)*85,c);
    n+=(t==1?2:1);
    if(check.failed()||check.checked()!=n)throw new AssertionError(tgt+" "+i);
   }
   steps+=check.checked();
   check.verify(1,0,987654,c);
   if(!check.failed())throw new AssertionError("forced mismatch failed");
  }
  System.out.println("LocalTests PASS: "+steps+" replayed quarter turns, reseeds, simultaneous turns and mismatch rejection");
 }
}
