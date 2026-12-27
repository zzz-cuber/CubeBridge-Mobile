// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import java.util.function.BooleanSupplier;

/** One optional pairing, no network or account. The setup secret stays in
 * private Android storage and native views. Never send it through the WebView. */
final class BuddySetup {
    static final int RELAY=1, HELPER=2;
    private final SharedPreferences prefs;
    private final Activity activity;
    private final Runnable changed;
    private final BooleanSupplier allowed;

    BuddySetup(Activity a,BooleanSupplier allowed,Runnable changed){
        activity=a;this.allowed=allowed;this.changed=changed;
        prefs=a.getSharedPreferences("local_observer",Context.MODE_PRIVATE);
    }
    String code(){return prefs.getString("code","");}
    int role(){return prefs.getInt("role",0);}
    private boolean current(){return !activity.isFinishing() && !activity.isDestroyed() && allowed.getAsBoolean();}
    private void save(int mode,String secret){
        if(!current())return;
        if(mode==0)prefs.edit().clear().apply();
        else prefs.edit().putString("code",secret).putInt("role",mode).apply();
        changed.run();
    }
    void show(){
        if(!current())return;
        int mode=role();
        String message="只有经常换广播地址、连上却不跟转时才需要。两台安卓设备各设置一次。以后中转端带名称广播时，在协助设备上打开本应用的三阶首页，保持亮屏即可。";
        if(mode!=0)message="本机是"+(mode==RELAY?"中转手机":"协助设备")+"。更换搭档时请在两端解除，再重新设置。\n\n"+message;
        AlertDialog.Builder b=new AlertDialog.Builder(activity).setTitle("常用协助设备").setMessage(message)
                .setNegativeButton("关闭",(d,w)->resumeHelper())
                .setOnCancelListener(d->resumeHelper());
        if(mode==0){
            b.setPositiveButton("本机做中转",(d,w)->createRelay(null));
            b.setNeutralButton("本机协助",(d,w)->join());
        }else{
            if(mode==RELAY)b.setPositiveButton("查看配对码",(d,w)->createRelay(code()));
            b.setNeutralButton("解除本机设置",(d,w)->{
                if(current())new AlertDialog.Builder(activity).setTitle("解除常用协助？")
                    .setMessage("本机将停止自动协助并删除配对码。已记住的广播可在三阶首页单独清除。")
                    .setPositiveButton("解除",(q,n)->save(0,""))
                    .setNegativeButton("取消",(q,n)->resumeHelper()).setOnCancelListener(q->resumeHelper()).show();
            });
        }
        b.show();
    }
    private void resumeHelper(){
        if(current() && role()==HELPER)changed.run();
    }
    private static void protect(AlertDialog dialog){
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void createRelay(String existing){
        if(!current())return;
        final String secret=existing==null?BuddyProof.generate():existing;
        TextView out=new TextView(activity);
        out.setTextSize(19);out.setTypeface(android.graphics.Typeface.MONOSPACE);
        out.setGravity(android.view.Gravity.CENTER);
        out.setSaveEnabled(false);out.setText(BuddyProof.display(secret));
        out.setPadding(8,20,8,20);
        AlertDialog.Builder b=new AlertDialog.Builder(activity).setTitle("中转手机 · 一次配对")
                .setMessage("另一台选「本机协助」，按顺序填写下方 7 组字符。请只给自己的设备，勿公开配对码。\n\n启用后，仅在转魔方星球的带名称广播页等待 30 秒。会自动应用协助端观察到的地址，收到查询并发出图案后记住本次标识。仅存本机。附近设备可见广播。")
                .setView(out);
        if(existing==null)b.setNegativeButton("取消",null).setPositiveButton("启用自动协助",(d,w)->save(RELAY,secret));
        else b.setNegativeButton("关闭",null);
        protect(b.create());
    }
    private void join(){
        if(!current())return;
        EditText input=new EditText(activity);
        input.setMaxLines(3);input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setHint("28 位配对码，可留空格");
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("协助设备 · 一次配对")
            .setMessage("填写中转端显示的 7 组配对码。以后打开三阶首页，前台搜寻 45 秒。对匹配的请求自动回传本次观察到的中转手机广播地址，附近设备可见。配对码仅存本机。可随时解除。")
            .setView(input).setNegativeButton("取消",null).setPositiveButton("启用自动协助",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String key=BuddyProof.normalize(input.getText().toString());
            if(key.isEmpty()){input.setError("请核对 7 组字符，配对码不含 0、1、I、O");return;}
            dialog.dismiss();save(HELPER,key);
        }));
        protect(dialog);
    }
}
