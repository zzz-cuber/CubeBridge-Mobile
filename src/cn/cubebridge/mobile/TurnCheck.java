// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/**
 * Observes four real turns while the player looks at the receiving practice screen.
 * There is deliberately no radio, move generator, write-back or timer input here.
 * A notification callback is local evidence only. A positive screen result always
 * requires the user's explicit answer for this subscription and attempt.
 */
final class TurnCheck {
    static final long RESPONSE=8000L;
    private static final int[] F={1,0,0,1}, T={0,0,2,2};
    private static final String[] N={"R","U","U′","R′"};
    private long revision,deadline;
    private int completed;
    private String phase="idle",reason="",initial="";
    private Cube expected;
    boolean testing(){return "move".equals(phase)||"sent".equals(phase)||"ask".equals(phase);}
    String phase(){return phase;}
    int done(){return completed;}
    String ticket(int epoch){return epoch+"-"+revision;}
    boolean current(String stamp,int epoch){return ticket(epoch).equals(stamp);}
    private void transition(String s){phase=s;revision++;}
    void clear(){
        completed=0;expected=null;initial=reason="";deadline=0;transition("idle");
    }
    void interrupted(String text){
        if("idle".equals(phase)||"retry".equals(phase)||"miss".equals(phase))return;
        retry(text);
    }
    private void retry(String why){
        expected=null;initial="";reason=why;deadline=0;transition("retry");
    }
    boolean act(String action,String stamp,int epoch,Cube state,long now,long last){
        if(!current(stamp,epoch)||state==null)return false;
        if("stepsBegin".equals(action)&&!testing()){
            completed=0;
            if(last>0&&now-last<650){retry("请先停手一秒，等前面的转动发完再试。");return true;}
            expected=state.copy();initial=state.facelets();reason="";deadline=0;transition("move");return true;
        }
        if("stepsStop".equals(action)&&testing()){clear();return true;}
        if(!"ask".equals(phase)||!initial.equals(state.facelets()))return false;
        if("stepsYes".equals(action))transition("match");
        else if("stepsNo".equals(action))transition("miss");
        else return false;
        expected=null;initial="";return true;
    }
    void snapshot(Cube actual){
        if(testing()&&(actual==null||expected==null||!expected.facelets().equals(actual.facelets())))
            retry("图案已变化。请核对两端，停手后再试。");
    }
    void move(Cube actual,int face,int turn,long now){
        if(!testing())return;
        if("sent".equals(phase)){retry("上一步还没有发送回调。请跟着提示慢拧，一次只转一面。");return;}
        if(!"move".equals(phase)){retry("确认前又收到转动，请重新核对。");return;}
        int n=completed;
        if(face>=0&&(F[n]!=face||T[n]!=turn)){
            retry("这一步和 "+N[n]+" 不同。先回到熟悉的图案，再重新核对。");return;
        }
        // For G2M the physical reader reports the full 2x2 snapshot per turn.
        // Compare it against the expected real move instead of guessing a code.
        expected.move(F[n],T[n]);
        if(actual==null||!expected.facelets().equals(actual.facelets())){
            retry("实物回传的图案和 "+N[n]+" 不符，请先核对方向和起始图案。");return;
        }
        deadline=now+RESPONSE;transition("sent");
    }
    void expire(long now){
        if("sent".equals(phase)&&now>=deadline)retry("等不到转动发送回调。请看原版是否还在连接，再重新核对。");
    }
    void delivered(long now){
        expire(now);
        if(!"sent".equals(phase)){
            if(testing())retry("收到上轮或额外的转动回调。请停手后重试。");
            return;
        }
        deadline=0;
        if(++completed==4){
            if(!expected.facelets().equals(initial))retry("四步后图案没有回到起点。");
            else transition("ask");
        }else transition("move");
    }
    String prompt(){
        switch(phase){
            case "move":return "现在拧 "+N[completed]+"，等下一步提示。";
            case "sent":return "已收到 "+N[completed]+"，先停手，等蓝牙发送回调。";
            case "ask":return "手机已收到四次发送回调。原版练习页是否每步都跟转，并回到起始图案？";
            case "match":return "你已确认原版练习页四步一致。进入房间后如有重连，请在练习页重测。";
            case "miss":return "你反馈原版没有跟转。先检查所选设备和图案，再看下方连接提示。";
            case "retry":return reason;
            default:return "先在原版 App 打开练习，核对起始图案。白顶绿前，慢拧四步。";
        }
    }
    String summary(){
        switch(phase){
            case "match":return "使用者确认练习页四步一致";
            case "miss":return "使用者反馈练习页未跟转";
            case "ask":return "四次发送回调，等待人工对照";
            case "move":case "sent":return "核对中 "+completed+"/4";
            case "retry":return "需重新核对。"+reason;
            default:return "未核对";
        }
    }
}
