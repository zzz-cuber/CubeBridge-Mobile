// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Real native confirmation and document intents, with in-memory Android providers. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={26,31,35})
@LooperMode(LooperMode.Mode.PAUSED)
public class PacketExportTest {
    private ActivityController<MainActivity> controller;
    private ServiceController<RelayService> service;
    private RelayService relay;
    private MainActivity activity;
    private final Uri location=Uri.parse("content://test.cubebridge/logs/synthetic.txt");
    private static Field field(Class<?> k,String name)throws Exception{
        Field f=k.getDeclaredField(name);f.setAccessible(true);return f;
    }
    @Before public void start()throws Exception{
        service=Robolectric.buildService(RelayService.class).create();relay=service.get();
        controller=Robolectric.buildActivity(MainActivity.class);activity=controller.get();
        activity.getPreferences(0).edit().putBoolean("nativePanel",true).commit();
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
            new ComponentName(activity,RelayService.class),relay.onBind(null));
        controller.setup();
        assertSame(relay,field(MainActivity.class,"service").get(activity));
        field(RelayService.class,"lastPackets").set(null,null);
    }
    @After public void dispose()throws Exception{
        field(RelayService.class,"lastPackets").set(null,null);
        controller.pause().stop().destroy();service.destroy();
    }
    private AlertDialog dialog()throws Exception{
        Method m=MainActivity.class.getDeclaredMethod("packetDialog");m.setAccessible(true);
        m.invoke(activity);return ShadowAlertDialog.getLatestAlertDialog();
    }
    private PacketTrace record()throws Exception{
        PacketTrace p=new PacketTrace(0,Build.VERSION.SDK_INT,true);
        PacketTrace.Port r=p.open(1,"iCarry",true,true);
        r.connected(4,"via=ATT");r.subscribed(5,23);
        r.put(21,"WRITE",0,"request=6",new byte[]{0,11,-1,42});
        p.finish(22);
        field(RelayService.class,"lastPackets").set(null,p);
        return p;
    }
    private ShadowActivity.IntentForResult choose()throws Exception{
        dialog().getButton(-1).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        ShadowActivity.IntentForResult result=shadowOf(activity).getNextStartedActivityForResult();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,result.intent.getAction());
        // Robolectric keeps separate activity and start-for-result histories.
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,shadowOf(activity).getNextStartedActivity().getAction());
        assertEquals("text/plain",result.intent.getType());
        assertTrue(result.intent.hasCategory(Intent.CATEGORY_OPENABLE));
        assertFalse(result.intent.hasExtra(Intent.EXTRA_TEXT));
        return result;
    }
    private void waitForWrite()throws Exception{
        Field f=field(MainActivity.class,"writingTrace");
        for(int t=0;t<500 && f.getBoolean(activity);t++){
            Thread.sleep(5);shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.MILLISECONDS);
        }
        assertFalse(f.getBoolean(activity));
    }
    @Test public void onlyNativeConsent()throws Exception{
        relay.choose("moyu","gan","B",3);
        assertFalse(relay.packetsArmed());
        AlertDialog ask=dialog();assertFalse(relay.packetsArmed());
        ask.getButton(-2).performClick();shadowOf(Looper.getMainLooper()).idle();
        assertFalse(relay.packetsArmed());
        dialog().getButton(-1).performClick();shadowOf(Looper.getMainLooper()).idle();
        assertTrue(relay.packetsArmed());assertNull(RelayService.lastPackets());
    }
    @Test public void saveAndShareFile()throws Exception{
        PacketTrace r=record();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        shadowOf(activity.getContentResolver()).registerOutputStream(location,bytes);
        ShadowActivity.IntentForResult picked=choose();
        activity.onActivityResult(picked.requestCode,Activity.RESULT_OK,new Intent().setData(location));
        waitForWrite();
        assertArrayEquals(r.export().getBytes(StandardCharsets.UTF_8),bytes.toByteArray());
        assertTrue(bytes.toString("UTF-8").contains("000BFF2A"));
        assertNull(shadowOf(activity).getNextStartedActivity());
        ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        Intent chooser=shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());
        Intent send=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND,send.getAction());
        assertEquals(location,send.getParcelableExtra(Intent.EXTRA_STREAM));
        assertEquals(location,send.getClipData().getItemAt(0).getUri());
        assertEquals(0,send.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        assertTrue((send.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0);
        assertFalse(send.hasExtra(Intent.EXTRA_TEXT));
    }
    @Test public void canceledChangedAndBadLocation()throws Exception{
        PacketTrace old=record();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        shadowOf(activity.getContentResolver()).registerOutputStream(location,bytes);
        activity.onActivityResult(choose().requestCode,Activity.RESULT_CANCELED,new Intent().setData(location));
        assertTrue(old.complete());assertEquals(0,bytes.size());
        activity.onActivityResult(choose().requestCode,Activity.RESULT_OK,new Intent().setData(Uri.parse("file:///ignore")));
        assertTrue(old.complete());assertEquals(0,bytes.size());
        ShadowActivity.IntentForResult stale=choose();
        assertTrue(relay.clearPackets(old));PacketTrace fresh=record();
        activity.onActivityResult(stale.requestCode,Activity.RESULT_OK,new Intent().setData(location));
        assertTrue(fresh.complete());assertEquals(0,bytes.size());
    }
    @Test public void writeFailureRetainsSource()throws Exception{
        PacketTrace r=record();
        shadowOf(activity.getContentResolver()).registerOutputStream(location,new OutputStream(){
            public void write(int b)throws IOException{throw new IOException("synthetic failure");}
        });
        activity.onActivityResult(choose().requestCode,Activity.RESULT_OK,new Intent().setData(location));
        waitForWrite();assertTrue(r.complete());assertTrue(r.export().contains("000BFF2A"));
        assertNull(shadowOf(activity).getNextStartedActivity());
    }
}
