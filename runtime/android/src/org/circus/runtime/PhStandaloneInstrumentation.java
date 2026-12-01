package org.circus.runtime;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.circus.core.*;
import org.circus.graphics.BufferedImage;

/** Real standalone Activity/assets/storage and original pending-choice input.
 * This runs only in the independently installed game package, never the library app. */
public final class PhStandaloneInstrumentation extends Instrumentation {
    private Bundle arguments;
    private RuntimeActivity activity;
    private Path output;
    private int checks;
    private final List<String> failures=new ArrayList<>();
    private final Map<String,Object> report=new LinkedHashMap<>();
    private final List<Object> inputs=new ArrayList<>();
    private String phase="initialization";
    private long deadline;
    private void check(boolean value,String why)throws IOException{checks++;if(!value)throw new IOException(why);}
    private void bounded()throws IOException{if(SystemClock.uptimeMillis()>deadline)throw new IOException("Standalone audit deadline: "+phase);if(activity!=null&&activity.failed)throw new IOException("RuntimeActivity failure: "+activity.error);}
    private <T>T worker(Callable<T> work)throws Exception{return activity.worker.submit(work).get(60,TimeUnit.SECONDS);}
    private DesktopDd engine()throws IOException{if(!(activity.engine instanceof DesktopDd))throw new IOException("Standalone did not select PH engine");return(DesktopDd)activity.engine;}
    private static String hash(String text)throws IOException{return Binary.sha256(text.getBytes("UTF-8"));}
    private static long bytes(File file)throws IOException{if(!file.exists())return 0;if(file.isFile())return file.length();long total=0;File[] children=file.listFiles();if(children==null)throw new IOException("Cannot enumerate private data");for(File child:children)total=Math.addExact(total,bytes(child));return total;}
    private Map<String,Object> disk()throws IOException{return Json.obj("files_bytes",bytes(getTargetContext().getFilesDir()),"cache_bytes",bytes(getTargetContext().getCacheDir()));}
    private static byte[] exact(InputStream in,long skip,int length)throws IOException{for(long done=0;done<skip;){long moved=in.skip(skip-done);if(moved>0){done+=moved;continue;}if(in.read()<0)throw new EOFException("Asset skip exceeded payload");done++;}byte[] out=new byte[length];int done=0;while(done<length){int n=in.read(out,done,length-done);if(n<=0)throw new EOFException("Asset stream ended early");done+=n;}return out;}
    private void assets()throws Exception{
        phase="installed APK random access";BundledGameStorage storage=new BundledGameStorage(getTargetContext().getAssets());
        long total=0;for(BundledResourceIndex.Entry entry:storage.index().entries())total=Math.addExact(total,entry.length);
        check(storage.paths().size()>1000&&total>Integer.MAX_VALUE,"Standalone contains its full large resource set");
        BundledResourceIndex.Entry tail=null;long absolute=-1;List<BundledResourceIndex.Entry> entries=storage.index().entries();
        for(int n=entries.size()-1;n>=0;n--){BundledResourceIndex.Entry entry=entries.get(n);if(!entry.path.toLowerCase(Locale.ROOT).contains("voice")||entry.length<4096)continue;
            try(AssetFileDescriptor fd=getTargetContext().getAssets().openFd(entry.asset)){long at=fd.getStartOffset()+entry.length-4096;if(at>Integer.MAX_VALUE){tail=entry;absolute=at;break;}}
        }
        check(tail!=null,"An actual VOICE asset tail lies beyond the signed 2GiB APK offset");final BundledResourceIndex.Entry entry=tail;long at=entry.length-4096;byte[] independent;
        try(AssetFileDescriptor fd=getTargetContext().getAssets().openFd(entry.asset);InputStream in=fd.createInputStream()){independent=exact(in,at,4096);}
        Archive.Source source=storage.source(entry.path);check(source.size()==entry.length,"Large stored asset exposes the indexed source length");
        check(Arrays.equals(independent,source.read(at,4096)),"Source pread above physical 2GiB equals independent bounded AssetFileDescriptor stream");
        try(Archive.Reader reader=source.openReader()){check(Arrays.equals(independent,reader.read(at,4096)),"Persistent reader retains full 64-bit APK offset");check(Arrays.equals(source.read(0,32),reader.read(0,32)),"Persistent reader can seek backwards without truncating offsets");}
        ByteArrayOutputStream copied=new ByteArrayOutputStream();source.copyTo(at,4096,copied);check(Arrays.equals(independent,copied.toByteArray()),"Streaming copy respects high-offset asset bounds");
        boolean rejected=false;try{source.read(entry.length-1,2);}catch(IOException expected){rejected=true;}check(rejected,"An asset read cannot cross into the next ZIP entry");
        Archive.Reader closed=source.openReader();closed.close();rejected=false;try{closed.read(at,1);}catch(IOException expected){rejected=true;}check(rejected,"Closed asset readers reject further use");
        report.put("bundled_assets",Json.obj("files",storage.paths().size(),"indexed_bytes",total,"late_voice_path",entry.path,"late_voice_asset",entry.asset,"relative_tail_offset",at,"physical_tail_offset",absolute,"sample_bytes",4096,"sample_sha256",Binary.sha256(independent),"independent_reference","AssetFileDescriptor.createInputStream, not custom pread","extracted",false));
    }
    private List<String> actions()throws Exception{return worker(()->{List<String> out=new ArrayList<>();for(DesktopEngine.Control c:engine().controls())out.add(c.action);return out;});}
    private void tick(DesktopDd e)throws Exception{
        bounded();
        for(int ch=0;ch<6;ch++)if(e.audioActive(ch)&&!e.audioLoop(ch))e.audioCompleted(ch,e.audioGeneration(ch));
        if(!e.movie().isEmpty())e.mediaCompleted(e.ticket());
        e.tick(1000);
    }
    private void settle()throws Exception{
        worker(()->{DesktopDd e=engine();for(int n=0;n<10000;n++){
            tick(e);
            if(e.menuWaiting()){if(e.host.ui.waiting)e.tick(400);return null;}if(e.textWaiting())return null;if(e.halted())throw new IOException("Unexpected PH halt");if(e.host.remainingMillis()<0)e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);
        }throw new IOException("PH presentation did not settle");});present();
    }
    private void present()throws Exception{BufferedImage image=worker(()->engine().render());runOnMainSync(()->activity.stage.present(image));waitForIdleSync();}
    private String frame(String name)throws Exception{
        return worker(()->{DesktopDd e=engine();e.hover(-100,-100);BufferedImage image=e.render();try{
            check(image.getWidth()==1280&&image.getHeight()==720,"Standalone PH frame dimensions: "+name);check(e.missingImages.isEmpty(),"All requested standalone images exist: "+name);
            try(OutputStream out=Files.newOutputStream(output.resolve(name+".png"))){org.circus.graphics.ImageIO.write(image,"png",out);}
            int[] pixels=image.getRGB(0,0,1280,720,null,0,1280);ByteBuffer b=ByteBuffer.allocate(pixels.length*4);for(int p:pixels)b.putInt(p);return Binary.sha256(b.array());
        }finally{image.flush();}});
    }
    private int[] controlPoint(String action)throws Exception{
        return worker(()->{for(DesktopEngine.Control c:engine().controls())if(c.action.equals(action))return new int[]{(c.left+c.right)/2,(c.top+c.bottom)/2};throw new IOException("Missing original standalone control "+action+" in "+engine().scriptName());});
    }
    private float[] stagePoint(int[] point)throws Exception{
        int[] size=new int[2];runOnMainSync(()->{size[0]=activity.stage.getWidth();size[1]=activity.stage.getHeight();});
        check(size[0]>0&&size[1]>0,"Real Stage is laid out");
        float scale=Math.min(size[0]/1280f,size[1]/720f);
        return new float[]{(size[0]-1280*scale)/2+point[0]*scale,(size[1]-720*scale)/2+point[1]*scale};
    }
    private void tap(String action,int[] point)throws Exception{
        phase="Stage touch "+action;
        check(point[0]>=0&&point[0]<1280&&point[1]>=0&&point[1]<720,"Pointer is on canvas: "+action);present();
        float[] screen=stagePoint(point);float x=screen[0],y=screen[1];
        runOnMainSync(()->{long now=SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,y,0),up=MotionEvent.obtain(now,now+40,MotionEvent.ACTION_UP,x,y,0);try{activity.stage.dispatchTouchEvent(down);activity.stage.dispatchTouchEvent(up);}finally{down.recycle();up.recycle();}});
        worker(()->null);inputs.add(Json.obj("action",action,"game_pointer",point,"Stage_pointer",new float[]{x,y},"input","Real Stage.dispatchTouchEvent ACTION_DOWN/UP"));
    }
    private void touch(String action)throws Exception{tap(action,controlPoint(action));settle();}
    private Map<String,Object> pending()throws Exception{return worker(()->{DesktopDd e=engine();List<Object> choices=new ArrayList<>();for(Dc3Host.Choice c:e.host.choices())choices.add(Json.obj("label_hex",Binary.hex(c.label()),"caption_sha256",hash(c.caption)));ByteArrayOutputStream b=new ByteArrayOutputStream();e.vm().variables.save(new DataOutputStream(b));return Json.obj("script",e.scriptName(),"pc",e.scriptOffset(),"status",e.vm().status().name(),"choices",choices,"ordinary_sha256",Binary.sha256(b.toByteArray()),"selected99_245",e.host.read(99,245));});}
    private void originalChoice()throws Exception{
        phase="real pending choice restore";String name=arguments==null?"ph-choice-before.sav":arguments.getString("choice_save","ph-choice-before.sav");Path root=getTargetContext().getFilesDir().getCanonicalFile().toPath(),file=root.resolve(Binary.safePath(name)).toRealPath();check(file.startsWith(root),"Pending-choice input is app-private");
        check(Files.size(file)>0&&Files.size(file)<8*1024*1024,"Pending-choice input is a bounded portable checkpoint");
        worker(()->{engine().restore(file);return null;});present();Map<String,Object> expected=pending();check(expected.get("script").equals("DC4_KYO20190208C1_M0")&&((Integer)expected.get("pc"))==0x222d&&expected.get("status").equals("WAIT_CHOICE"),"Actual first original PH choice is restored, not a synthetic choice menu");check(((List<?>)expected.get("choices")).size()==3,"All three original candidates remain pending");
        String before=frame("choice-before");report.put("pending_choice",expected);report.put("pending_file_sha256",Binary.sha256(Files.readAllBytes(file)));
        runOnMainSync(()->activity.onBackPressed());worker(()->null);settle();check(worker(()->engine().scriptName()).equalsIgnoreCase("ADVMENU"),"Actual Android back handler opens original ADVMENU while choosing");check(!worker(()->engine().host.choosing()),"Choice buttons are suspended behind the original menu");frame("choice-system-menu");
        touch("return");check(Json.text(expected).equals(Json.text(pending())),"Cancel returns to unchanged candidate labels/captions/script/PC/variables");check(before.equals(frame("choice-after-cancel")),"Cancel restores every same-platform pending-choice pixel");
        runOnMainSync(()->activity.onBackPressed());worker(()->null);settle();touch("save");frame("choice-save-menu");final int slot=worker(()->engine().host.gridSlot(0));Path saved=worker(()->engine().saveDirectory.resolve("slot-"+slot+".sav"));touch("@slot:0");touch(":y");check(Files.isRegularFile(saved),"Original SAVE writes its selected user slot through Stage touch");
        touch("gomenu02");touch("@slot:0");touch(":y");check(Json.text(expected).equals(Json.text(pending())),"Stage-touch original LOAD restores all pending choices and the exact ordinary variables");check(before.equals(frame("choice-after-original-load")),"Original LOAD restores every same-platform choice pixel");
        worker(()->{DesktopDd old=engine();activity.restartAfterProgress();check(activity.engine!=old,"Cold restore uses a new production engine instance");engine().restore(saved);return null;});present();check(Json.text(expected).equals(Json.text(pending())),"New Activity engine restores the untouched original pending choice");check(before.equals(frame("choice-after-cold")),"Cold same-platform image equals the pre-save image");
        report.put("choice_save_load",Json.obj("pass",true,"slot",slot,"slot_bytes",Files.size(saved),"slot_sha256",Binary.sha256(Files.readAllBytes(saved)),"pixel_sha256",before,"native_windows_slot_import",false,"candidate_committed",false));
    }
    private void openSave()throws Exception{
        runOnMainSync(()->activity.onBackPressed());worker(()->null);settle();touch("save");
    }
    private void confirmMenuIsolation(String script,String action,String capture)throws Exception{
        int[] slot=controlPoint("@slot:0");
        touch(action);
        int confirmation=worker(()->engine().host.ui.activeConfirmation);
        List<String> modalActions=actions();
        int kind=action.equals("gomenu04")?4:0;
        check(confirmation==kind&&modalActions.contains(":y")&&modalActions.contains(":n")
                &&!modalActions.contains("@slot:0"),"Confirmation owns input in "+script+" / "+action);
        frame(capture);
        tap("underlying "+script+" slot",slot);settle();
        check(worker(()->engine().scriptName().equalsIgnoreCase(script)&&engine().host.ui.activeConfirmation==confirmation)
                &&modalActions.equals(actions()),"Tapping a slot outside the confirmation leaves the confirmation open");
        touch(":n");
        check(worker(()->engine().scriptName().equalsIgnoreCase(script)&&engine().host.ui.activeConfirmation<0)
                &&actions().contains("@slot:0"),"Cancel restores "+script+" and its slots");
    }
    private String replayCaptionFrame(String capture,int[] point)throws Exception{
        float[] screen=stagePoint(point);
        runOnMainSync(()->{
            long now=SystemClock.uptimeMillis();
            MotionEvent hover=MotionEvent.obtain(now,now,MotionEvent.ACTION_HOVER_MOVE,screen[0],screen[1],0);
            try{activity.stage.onGenericMotionEvent(hover);}finally{hover.recycle();}
        });
        return worker(()->{
            DesktopDd e=engine();BufferedImage image=e.render();
            try{
                check(e.missingImages.isEmpty(),"Original Scene Replay images resolve");
                try(OutputStream out=Files.newOutputStream(output.resolve(capture+".png"))){org.circus.graphics.ImageIO.write(image,"png",out);}
                int[] pixels=image.getRGB(520,48,620,27,null,0,620);
                ByteBuffer bytes=ByteBuffer.allocate(pixels.length*4);for(int pixel:pixels)bytes.putInt(pixel);
                return Binary.sha256(bytes.array());
            }finally{image.flush();}
        });
    }
    private void sceneReplayCaptions()throws Exception{
        worker(()->{engine().host.write(98,89,1);engine().host.write(98,90,1);return null;});
        touch("extra");touch("scemode");touch("nin");
        check(worker(()->engine().scriptName().equalsIgnoreCase("SCE_NIN")),"Original Nino Scene Replay route");
        String idle=replayCaptionFrame("scenario-nino-idle",new int[]{500,110});
        String first=replayCaptionFrame("scenario-nino-first",controlPoint("sce89"));
        String second=replayCaptionFrame("scenario-nino-second",controlPoint("sce90"));
        check(!idle.equals(first)&&!idle.equals(second)&&!first.equals(second),"Replay hover switches the title to the active thumbnail");
        check(idle.equals(replayCaptionFrame("scenario-nino-cleared",new int[]{500,110})),"Replay title clears when the pointer leaves thumbnails");
        report.put("nino_replay_captions",Json.obj("idle",idle,"scene_89",first,"scene_90",second));
    }
    private void saveLoadConfirmations()throws Exception{
        worker(()->{engine().host.write(93,0,0);engine().host.write(93,4,0);return null;});
        byte[] story=worker(()->engine().snapshot());
        openSave();
        confirmMenuIsolation("SAVE","gomenu04","save-title-confirm");
        confirmMenuIsolation("SAVE","gomenu05","save-end-confirm");
        touch("gomenu04");touch(":y");
        check(worker(()->engine().scriptName().equalsIgnoreCase("MAIN"))&&actions().contains("sce_start"),
                "Confirming return to title from SAVE reaches the original title");

        worker(()->{engine().restore(story);return null;});openSave();
        touch("gomenu02");
        confirmMenuIsolation("LOAD","gomenu04","load-title-confirm");
        confirmMenuIsolation("LOAD","gomenu05","load-end-confirm");
        touch("gomenu04");touch(":y");
        check(worker(()->engine().scriptName().equalsIgnoreCase("MAIN"))&&actions().contains("sce_start"),
                "Confirming return to title from LOAD reaches the original title");
        sceneReplayCaptions();

        for(String script:new String[]{"SAVE","LOAD"}){
            worker(()->{engine().restore(story);return null;});openSave();
            if(script.equals("LOAD"))touch("gomenu02");
            touch("gomenu05");tap(":y",controlPoint(":y"));
            String blocked=worker(()->{
                DesktopDd e=engine();
                for(int n=0;n<100&&!e.exitRequested()&&!e.halted();n++)tick(e);
                return e.exitRequested()?null:e.scriptName()+" @0x"+Integer.toHexString(e.scriptOffset());
            });
            check(blocked==null,"Confirming END from "+script+" stalled at "+blocked);
        }
        worker(()->{engine().restore(story);return null;});
        report.put("save_load_modals",Json.obj("save_title_cancel",true,"save_end_cancel",true,"load_title_cancel",true,
                "load_end_cancel",true,"save_title_confirm",true,"load_title_confirm",true,"save_end_confirm",true,"load_end_confirm",true));
    }
    private void advanceToPortraitLine(String script,int pc)throws Exception{
        worker(()->{
            DesktopDd e=engine();
            for(int n=0;n<400;n++){
                if(!e.scriptName().equalsIgnoreCase(script))break;
                if(e.textWaiting()){
                    if(e.scriptOffset()==pc)return null;
                    e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);
                    e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);
                }else if(e.host.remainingMillis()<0)e.click(640,360,false);
                tick(e);
            }
            throw new IOException("Original portrait checkpoint did not reach 0x"+Integer.toHexString(pc));
        });
    }
    private void verifyPortraitLine(String script,int pc,String bg,String face,String capture)throws Exception{
        check(worker(()->{
            DesktopDd e=engine();
            Dc3Scene scene=e.host.scene;
            return e.textWaiting()&&e.scriptName().equalsIgnoreCase(script)&&e.scriptOffset()==pc
                    &&scene.slots[1].resource.equals(bg)&&scene.slots[scene.layout.face].resource.equals(face)
                    &&scene.slots[scene.layout.face+1].resource.isEmpty();
        }),"Original CG and dialogue portrait at "+capture);
        frame(capture);
    }
    private void storyPortraits()throws Exception{
        phase="Original PH dialogue portraits";
        Path files=getTargetContext().getFilesDir().toPath();
        byte[] reported=Files.readAllBytes(files.resolve("ph-portrait-reported.core"));
        byte[] earlier=Files.readAllBytes(files.resolve("ph-portrait-before.core"));
        byte[] explicit=Files.readAllBytes(files.resolve("ph-portrait-explicit.core"));
        byte[] sameBackground=Files.readAllBytes(files.resolve("ph-portrait-same-bg.core"));
        String arisaki="DC4_ASA20200406A";
        String nino="DC4_MIA20190315C";
        worker(()->{engine().restore(reported);return null;});
        verifyPortraitLine(arisaki,0x908c,"BG\\DC4_EV_ASA12A","","portrait-old-cg-save");
        worker(()->{engine().restore(explicit);return null;});
        verifyPortraitLine(arisaki,0x918d,"BG\\DC4_EV_ASA12E","FACE\\ASU_C2_A07,FACE\\ASU_C","portrait-old-explicit-save");
        worker(()->{engine().restore(earlier);return null;});
        verifyPortraitLine(arisaki,0x86bf,"BG\\BG003A","FACE\\IZU_B1_A06,FACE\\IZU_B","portrait-before-cg");
        advanceToPortraitLine(arisaki,0x908c);
        verifyPortraitLine(arisaki,0x908c,"BG\\DC4_EV_ASA12A","","portrait-cg-transition");
        advanceToPortraitLine(arisaki,0x918d);
        verifyPortraitLine(arisaki,0x918d,"BG\\DC4_EV_ASA12E","FACE\\ASU_C2_A07,FACE\\ASU_C","portrait-explicit-after-cg");
        worker(()->{engine().restore(sameBackground);return null;});
        verifyPortraitLine(nino,0x44fb,"BG\\BG045B","FACE\\NIN_A1_AB06,FACE\\NIN_A","portrait-nino-before-advance");
        advanceToPortraitLine(nino,0x4519);
        verifyPortraitLine(nino,0x4519,"BG\\BG045B","","portrait-nino-after-advance");
        report.put("same_background_portrait",Json.obj("script",nino,"before_wait",0x44fb,"after_wait",0x4519,"pass",true));
        report.put("arisaki_portrait",Json.obj("script",arisaki,"reported_wait",0x908c,"explicit_wait",0x918d,
                "old_save_recovery",true,"true_scene_transitions",true,"explicit_face_retained",true));
    }
    private void activity()throws Exception{
        phase="standalone launch";check(getTargetContext().getPackageName().equals("org.circus.dc4ph.cn"),"Audit targets the dedicated PH app rather than the multi-game runtime");check(getTargetContext().getContentResolver().getPersistedUriPermissions().isEmpty(),"Standalone launch needs no external directory grant");
        report.put("disk_before_launch",disk());activity=(RuntimeActivity)startActivitySync(new Intent(getTargetContext(),RuntimeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        long started=SystemClock.uptimeMillis();while(activity.engine==null||activity.firstPresentationNanos==0){bounded();if(SystemClock.uptimeMillis()-started>90000)throw new IOException("Cold Activity startup deadline");SystemClock.sleep(50);}
        runOnMainSync(()->activity.pauseTools());worker(()->null);waitForIdleSync();check(activity.bundled,"Actual Activity selects bundled read-only storage");check(!activity.getIntent().hasExtra("tree")&&!activity.getIntent().hasExtra("range_pack")&&!activity.getIntent().getBooleanExtra("audit",false),"Normal standalone startup uses assets without a SAF/range/audit shortcut");
        check(worker(()->engine().resources.profileId).equals("dc4ph-abb6"),"Real Activity detects the independent PH engine");check(worker(()->engine().codec.fingerprint).equals("b293c82a9b1c507f99ec11d07ff99c3f631c86f8d30ad77f1b02d405b2978b5e"),"Real Activity derives the 2999-pair font substitution from bundled originals");
        settle();for(int n=0;n<12&&!actions().contains("sce_start");n++){String action=null;for(String option:new String[]{"window","03","02"})if(actions().contains(option)){action=option;break;}if(action==null)throw new IOException("Unexpected standalone startup "+actions());touch(action);}
        check(actions().contains("sce_start"),"Normal standalone app reaches its original title");frame("title");report.put("title_actions",actions());touch("sce_start");
        for(int n=1;n<=20;n++){check(worker(()->engine().textWaiting()),"Original title starts readable story wait "+n);check(!worker(()->engine().body()).contains("\ufffd"),"Standalone story has no replacement characters at "+n);if(n==1||n==20)frame("body-"+n);if(n<20){worker(()->{DesktopDd e=engine();e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);return null;});settle();}}
        report.put("natural_story_waits",20);report.put("disk_after_cold_start_and_story",disk());originalChoice();saveLoadConfirmations();storyPortraits();
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);arguments=args;start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        deadline=SystemClock.uptimeMillis()+600000;output=Files.createTempDirectory(getTargetContext().getFilesDir().toPath(),"ph-standalone-audit-");report.put("scope","Installed dedicated APK, real normal RuntimeActivity, direct AssetManager STORED resources, real Stage MotionEvents and Android back handler; controlled time/media completion only after normal initial presentation. All output belongs to this independent emulator game app.");report.put("phone_touched",false);report.put("original_EXE_executed",false);assets();activity();
    }catch(Throwable failure){failures.add(phase+": "+failure);report.put("failure_class",failure.getClass().getName());}
    finally{
        if(activity!=null&&!activity.closed){try{runOnMainSync(()->activity.finish());waitForIdleSync();check(activity.worker.awaitTermination(30,TimeUnit.SECONDS),"Activity exit closes media players and its worker");}catch(Exception e){failures.add("Activity cleanup: "+e);}}
        try{long files=bytes(getTargetContext().getFilesDir()),cache=bytes(getTargetContext().getCacheDir());check(files+cache<100L*1024*1024,"Playing and saving does not extract a second full game copy");report.put("disk_after_exit",Json.obj("files_bytes",files,"cache_bytes",cache,"limit_bytes",100L*1024*1024));}catch(Exception e){failures.add("Storage duplication check: "+e);}
        report.put("checks",checks);report.put("inputs",inputs);report.put("failures",failures);report.put("pass",failures.isEmpty());report.put("output",output==null?"":output.toString());
        try{if(output!=null)Files.write(output.resolve("report.json"),(Json.text(report)+"\n").getBytes("UTF-8"));}catch(IOException e){failures.add("Writing standalone report: "+e);report.put("pass",false);}
        result.putString("stream","REPORT "+Json.text(report)+"\n");finish(failures.isEmpty()?-1:0,result);
    }}
}
