// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.*;

/** Read-only phone PiP. Only the active source's observed facelets are drawn. */
final class CubeMiniView extends View {
    private static final int[] COLORS={0xfff8fbff,0xfffa575c,0xff15c791,0xffffd641,0xffff993e,0xff428dff};
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cell=new Path();
    private String faces="",steps="",last="",status="",hint="";
    private int order=3,tint=0xff7af1cc;
    private boolean valid;
    private final Typeface bold=Typeface.create("sans-serif-medium",Typeface.BOLD);
    CubeMiniView(Context c){super(c);setBackgroundColor(0xff0f2444);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    void update(JSONObject view){
        order=view.optInt("order",3);
        faces=view.optString("faces");
        valid=(order==3||order==2)&&faces.length()==6*order*order&&faces.matches("[URFDLB]+")
            &&view.optBoolean("ready")&&!view.optBoolean("recovering");
        JSONArray moves=view.optJSONArray("moves");
        StringBuilder seq=new StringBuilder();
        if(moves!=null)for(int i=Math.max(0,moves.length()-4);i<moves.length();i++)
            seq.append(moves.optString(i)).append("  ");
        steps=view.optInt("turns")+" 步";last=seq.toString().trim();
        boolean waiting=view.optBoolean("approval")||view.optBoolean("writing");
        if(!view.optBoolean("running"))status="已停止";
        else if(!valid)status=view.optBoolean("recovering")?"重读图案":"等待实体";
        else if(waiting)status=view.optBoolean("writing")?"等待回读":"放大确认";
        else if("match".equals(view.optString("fourPhase")))status="已人工核对";
        else if("miss".equals(view.optString("fourPhase")))status="未跟转";
        else if("ask".equals(view.optString("fourPhase")))status="请核对画面";
        else if("retry".equals(view.optString("fourPhase")))status="需重新核对";
        else if("move".equals(view.optString("fourPhase"))||"sent".equals(view.optString("fourPhase")))
            status="四步核对 "+view.optInt("fourCount")+"/4";
        else if(view.optBoolean("solo"))status="本机跟转";
        else if("SUBSCRIBED".equals(view.optString("stage")))status="已订阅";
        else status="等待对端";
        tint=!valid||waiting||status.equals("未跟转")||status.startsWith("等待")||status.equals("需重新核对")||status.equals("请核对画面")?0xffffd081:0xff70e8c2;
        int power=view.optInt("battery",-1);
        hint=order+"×"+order+(valid?(view.optBoolean("solved")?"  已复原":"  未复原"):"")+
              (power>=0?"  "+power+"%":"");
        setContentDescription(status+"，"+hint+"，"+steps+"，"+last);
        invalidate();
    }
    private void text(Canvas c,String s,float x,float y,int color,float size,float width,boolean heavy){
        brush.setTypeface(heavy?bold:Typeface.DEFAULT);brush.setColor(color);brush.setTextSize(size);
        float w=brush.measureText(s);if(w>width)brush.setTextSize(size*width/w);
        c.drawText(s,x,y,brush);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float scale=Math.min(getWidth()/320f,getHeight()/156f);
        if(scale<=0)return;
        c.save();c.translate((getWidth()-320*scale)/2,(getHeight()-156*scale)/2);c.scale(scale,scale);
        face(c,0,73,15,57,29,-57,29);
        face(c,2,16,44,57,29,0,64);
        face(c,1,73,73,57,-29,0,64);
        brush.setColor(tint);c.drawCircle(151,26,4.4f,brush);
        text(c,status,164,33,tint,20,144,true);
        text(c,steps,146,80,Color.WHITE,40,162,true);
        text(c,last.isEmpty()?"等待转动":last,148,111,0xffdae8ff,22,158,true);
        text(c,hint,148,139,0xffabc3e4,16,163,false);
        c.restore();
    }
    private void face(Canvas c,int face,float ox,float oy,float dx,float dy,float ex,float ey){
        int n=order==2?2:3;
        for(int row=0;row<n;row++)for(int col=0;col<n;col++){
            float a=(col+.05f)/n,b=(row+.05f)/n,x=ox+a*dx+b*ex,y=oy+a*dy+b*ey,k=.9f/n;
            cell.rewind();cell.moveTo(x,y);cell.rLineTo(dx*k,dy*k);cell.rLineTo(ex*k,ey*k);cell.rLineTo(-dx*k,-dy*k);cell.close();
            brush.setColor(valid?COLORS["URFDLB".indexOf(faces.charAt(face*n*n+row*n+col))]:0xff345175);
            c.drawPath(cell,brush);
        }
    }
}
