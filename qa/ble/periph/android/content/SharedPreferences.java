package android.content;
public class SharedPreferences {
 public static Long local; public boolean contains(String k){return local!=null;}
 public long getLong(String k,long x){return local==null?x:local;}
 public SharedPreferences edit(){return this;} public SharedPreferences putLong(String k,long v){local=v;return this;} public void apply(){}
}