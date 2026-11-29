package org.circus.runtime;

import android.app.Instrumentation;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.circus.core.*;
import org.circus.graphics.BufferedImage;

/** Explicit fingerprint-guarded PH Chinese ART/Canvas audit. Data comes from a private exact
 * RangeStorage pack; no library, shared save, SAF grant or Activity is modified.
 * This first-stage harness does not launch RuntimeActivity or synthesize touch. */
public final class PhChineseStartupInstrumentation extends Instrumentation {
    private Bundle arguments;
    private int checks,backgroundFrames,kanaCodepoints,cjkCodepoints;
    private long deadline;
    private Path output;
    private DesktopDd engine;
    private final List<String> failures=new ArrayList<>();
    private final Map<String,Object> report=new LinkedHashMap<>();
    private final List<Map<String,Object>> bodySteps=new ArrayList<>(),sounds=new ArrayList<>(),menuSteps=new ArrayList<>();
    private final Set<String> decodedSounds=new TreeSet<>(),backgrounds=new TreeSet<>();
    private String phase="initialization";
    private void check(boolean ok,String why){checks++;if(!ok)failures.add(why);}
    private void bounded()throws IOException{if(SystemClock.uptimeMillis()>deadline)throw new IOException("PH audit deadline during "+phase);}
    private static Set<String> actions(DesktopDd e){Set<String> result=new LinkedHashSet<>();for(DesktopEngine.Control c:e.controls())if(!c.action.isEmpty())result.add(c.action);return result;}
    private static byte[] macroState(DesktopDd e)throws IOException{ByteArrayOutputStream bytes=new ByteArrayOutputStream();((Dc4Host)e.host).phMacros.save(new DataOutputStream(bytes));return bytes.toByteArray();}
    private static String fileHash(Path path)throws Exception{
        java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");byte[] block=new byte[65536];
        try(InputStream input=Files.newInputStream(path)){for(int count;(count=input.read(block))!=-1;)hash.update(block,0,count);}
        return Binary.hex(hash.digest());
    }
    private static int recordedMacros(DesktopDd e){int n=0;for(int group=0;group<10;group++)n+=((Dc4Host)e.host).phMacros.recordedCount(group);return n;}
    private static String frameHash(BufferedImage image)throws IOException{
        int[] pixels=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());byte[] bytes=new byte[pixels.length*4];
        for(int n=0;n<pixels.length;n++){int p=pixels[n],at=n*4;bytes[at]=(byte)(p>>>24);bytes[at+1]=(byte)(p>>>16);bytes[at+2]=(byte)(p>>>8);bytes[at+3]=(byte)p;}return Binary.sha256(bytes);
    }
    private void frame(String name)throws Exception{
        bounded();BufferedImage image=engine.render();
        try{
            check(image.getWidth()==1280&&image.getHeight()==720,"Native PH Canvas remains1280x720 at "+name);
            int nonblack=0;for(int y=0;y<720;y+=12)for(int x=0;x<1280;x+=12)if((image.getRGB(x,y)&0xffffff)!=0)nonblack++;
            if(name.equals("title"))check(nonblack>1000,"Original PH title visibly occupies the Canvas");
            if(name.equals("title")||name.equals("body-01")||name.equals("body-20")||name.equals("body-74")||name.startsWith("native-")||name.startsWith("actual-")){
                try(OutputStream png=Files.newOutputStream(output.resolve(name+".png"))){org.circus.graphics.ImageIO.write(image,"png",png);}
            }
            String background=engine.host.scene.published.layers[1].resource;
            if(!background.isEmpty()&&!background.equals("@ui-capture")){
                Crx.Image raw=engine.resources.image(background);backgrounds.add(background);backgroundFrames++;
                check(raw.width>0&&raw.height>0,"Explicit original PH background decodes at "+name);
            }
            check(engine.missingImages.isEmpty(),"Requested PH images exist at "+name);
        }finally{image.flush();}
    }
    private void audio()throws Exception{
        for(int channel=0;channel<6;channel++){
            String source=engine.audio(channel);
            if(engine.audioActive(channel)&&!source.isEmpty()&&decodedSounds.add(source)){
                Xpcm sound=engine.resources.audio(source);
                check(sound.payload.length>0&&(sound.codec.equals("ogg")||sound.codec.equals("pcm")),"Original PH audio container/PCM transform succeeds");
                sounds.add(Json.obj("resource",source,"channel",channel,"codec",sound.codec,"payload_bytes",sound.payload.length,"sample_rate",sound.sampleRate,"channels",sound.channels,"bits",sound.bits,"payload_sha256",Binary.sha256(sound.payload)));
            }
            // Core flow uses controlled media completion. Actual output has an
            // optional separately labeled MediaPlayer phase below.
            if(engine.audioActive(channel)&&!engine.audioLoop(channel))engine.audioCompleted(channel,engine.audioGeneration(channel));
        }
        if(!engine.movie().isEmpty())engine.mediaCompleted(engine.ticket());
    }
    private void settle(boolean story)throws Exception{
        for(int n=0;n<6000;n++){
            bounded();audio();engine.vm().signalHost(engine.ticket(),MesVm.HostSignal.TEXT_COMPLETE);engine.tick(1000);
            if(engine.textWaiting()&&!engine.body().isEmpty()){
                engine.vm().signalHost(engine.ticket(),MesVm.HostSignal.TEXT_COMPLETE);
                if(story)return;throw new IOException("Unexpected PH story before title/start action");
            }
            if(engine.menuWaiting()){
                // PH78 can publish a waiting menu at the first animation tick,
                // while its buttons still start outside the1280x720 viewport.
                // Advance the real UI owner before enumerating fresh controls.
                engine.tick(400);bounded();
                if(engine.menuWaiting())return;
            }
            if(engine.halted())throw new IOException("PH script halted before expected presentation");
            if(engine.host.remainingMillis()<0)engine.vm().signalHost(engine.ticket(),MesVm.HostSignal.ADVANCE);
        }throw new IOException("PH script did not reach a stable presentation");
    }
    private void chooseVisible(String action)throws Exception{
        DesktopEngine.Control chosen=null;for(DesktopEngine.Control control:engine.controls())if(control.action.equals(action)){chosen=control;break;}
        if(chosen==null)throw new IOException("Original PH control disappeared after menu settle: "+action);
        int x=(chosen.left+chosen.right)/2,y=(chosen.top+chosen.bottom)/2;
        boolean visible=chosen.right>chosen.left&&chosen.bottom>chosen.top&&x>=0&&x<1280&&y>=0&&y<720;
        check(visible,"Original PH control center lies inside the settled Canvas: "+action);
        if(!visible)throw new IOException("Off-screen original PH control "+action+" at "+x+","+y);
        menuSteps.add(Json.obj("script",engine.scriptName(),"pc",engine.scriptOffset(),"ticket",engine.ticket(),"action",action,"bounds",new int[]{chosen.left,chosen.top,chosen.right,chosen.bottom},"pointer",new int[]{x,y},"settled_ms",400));
        engine.pointerDown(x,y);engine.pointerUp(x,y);
    }
    private void titleAndStart()throws Exception{
        phase="title";boolean title=false;
        for(int menus=0;menus<16;menus++){
            settle(false);Set<String> available=actions(engine);
            if(available.contains("start")||available.contains("sce_start")){
                check(!title,"Natural original title reached once");title=true;frame("title");report.put("title_actions",available);
            }
            String chosen=null;for(String candidate:new String[]{"window","03","02","sce_start","start","menu01","sel01","sceselect01"})if(available.contains(candidate)){chosen=candidate;break;}
            if(chosen==null)throw new IOException("Unresolved original PH startup controls "+available);
            chooseVisible(chosen);
            try{settle(true);}catch(Exception failure){throw new IOException("After original action "+chosen+": "+failure,failure);}
            if(engine.textWaiting()){
                check(title,"Natural title/start selection precedes story");return;
            }
        }throw new IOException("Too many original menus before PH story");
    }
    private Map<String,Object> position()throws IOException{
        int macros=recordedMacros(engine),pending=((Dc4Host)engine.host).phMacros.pendingCount();
        return Json.obj("script",engine.scriptName(),"pc",engine.scriptOffset(),"body_sha256",Binary.sha256(engine.body().getBytes("UTF-8")),"macro_sha256",Binary.sha256(macroState(engine)),"recorded_macro_commands",macros,"pending_macro_events",pending);
    }
    private void body(int index,JSONArray expected)throws Exception{
        phase="body-"+index;Map<String,Object> state=position();bodySteps.add(state);
        for(int n=0;n<engine.body().length();n++){char c=engine.body().charAt(n);if(c>=0x3040&&c<=0x30ff)kanaCodepoints++;if(c>=0x3400&&c<=0x9fff)cjkCodepoints++;}
        check(!engine.body().contains("\ufffd"),"Strict CP932 story has no replacement characters at wait "+index);
        if(expected!=null){
            JSONObject actual=expected.getJSONObject(index-1);
            check(actual.getString("script").equals(engine.scriptName())&&actual.getInt("pc")==engine.scriptOffset()&&actual.getString("body_sha256").equals(state.get("body_sha256")),"ART story matches separately recorded JVM script/PC/mapped body at wait "+index);
        }
        frame(String.format(Locale.ROOT,"body-%02d",index));audio();
    }
    private void saveRestore()throws Exception{
        phase="portable save/restore";String body=engine.body(),script=engine.scriptName();int pc=engine.scriptOffset();byte[] macros=macroState(engine);
        engine.playbackMillis(100000);BufferedImage before=engine.render();String beforeHash;try{beforeHash=frameHash(before);}finally{before.flush();}
        Path save=output.resolve("story.sav");engine.save(save);engine.restore(save);
        check(script.equals(engine.scriptName())&&pc==engine.scriptOffset()&&body.equals(engine.body()),"Portable file save/restore retains PH script/PC/body");
        check(Arrays.equals(macros,macroState(engine)),"Portable file save/restore retains PH recording/replay scheduler state");
        BufferedImage after=engine.render();try{check(beforeHash.equals(frameHash(after)),"Portable file restore retains exact same-platform Canvas pixels");}finally{after.flush();}
        byte[] snapshot=engine.snapshot();coldRestore(snapshot,script,pc,body,beforeHash);engine.tick(35);String future=Binary.sha256(macroState(engine));BufferedImage a=engine.render();String pixels;try{pixels=frameHash(a);}finally{a.flush();}
        engine.restore(snapshot);engine.tick(35);BufferedImage b=engine.render();try{check(future.equals(Binary.sha256(macroState(engine)))&&pixels.equals(frameHash(b)),"PH restored macro clock produces the same35ms future state and Canvas");}finally{b.flush();}
        engine.restore(snapshot);report.put("portable_save",Json.obj("file",save.toString(),"bytes",Files.size(save),"sha256",Binary.sha256(Files.readAllBytes(save)),"macro_commands_at_save",recordedMacros(engine),"pending_macro_events_at_save",((Dc4Host)engine.host).phMacros.pendingCount(),"original_Windows_story_import_tested",false));
    }
    /** Optional actual Save/Load round trip, entered through the original
     * visible story toolbar and original slot/confirmation controls. */
    private void originalSaveLoad()throws Exception{
        phase="original Save/Load";String script=engine.scriptName(),body=engine.body();int pc=engine.scriptOffset();
        chooseVisible(":ds");settle(false);
        for(String action:new String[]{"@slot:0",":y","gomenu02","@slot:0",":y"}){chooseVisible(action);settle(true);}
        check(engine.textWaiting()&&script.equals(engine.scriptName())&&pc==engine.scriptOffset()&&body.equals(engine.body()),"Original PH Save/Load restores the exact mapped story text and PC");
        frame("native-save-load");report.put("original_save_load",true);
    }
    private void coldRestore(byte[] snapshot,String script,int pc,String body,String beforeHash)throws Exception{
        DesktopDd cold=new DesktopDd(engine.resources,engine.codec,true);cold.restore(snapshot);
        check(cold!=engine&&script.equals(cold.scriptName())&&pc==cold.scriptOffset()&&body.equals(cold.body()),"A new production PH engine cold-restores exact mapped text and PC");
        check(cold.codec.fingerprint.equals(engine.codec.fingerprint),"Cold restore retains the selected font mapping identity");
        BufferedImage frame=cold.render();try{check(beforeHash.equals(frameHash(frame)),"A new PH engine retains same-platform Canvas pixels after cold restore");}finally{frame.flush();}
        report.put("cold_new_engine_restore",true);
    }
    private SelectedSaveFile.Source selected(String id,byte[] bytes)throws Exception{
        return SelectedSaveFile.open(getTargetContext().getContentResolver(),Dc4ProgressImportInstrumentation.Documents.publish(id,bytes));
    }
    private void settleGallery()throws Exception{
        for(int n=0;n<3000;n++){
            bounded();audio();engine.tick(1000);
            if(engine.menuWaiting()){engine.tick(400);if(engine.menuWaiting())return;}
            if(engine.textWaiting()||engine.host.remainingMillis()<0)return;
            if(engine.halted())throw new IOException("Actual PH gallery halted at "+engine.scriptName());
        }throw new IOException("Actual PH gallery presentation deadline");
    }
    /** Real source through the shipping ContentResolver source boundary; the
     * picker itself remains the existing Launcher workflow, not claimed here. */
    private void actualProgressGallery()throws Exception{
        phase="actual selected-file progress import";
        String pack=arguments==null?"ph-cn-gallery.pack":arguments.getString("gallery_pack","ph-cn-gallery.pack");
        String sourceName=arguments==null?"ph-cn-actual-system.dat":arguments.getString("native_system","ph-cn-actual-system.dat");
        byte[] bytes=Files.readAllBytes(privateFile(sourceName));String sourceHash=Binary.sha256(bytes);
        check(bytes.length==21368&&sourceHash.equals("d2c167152a091a33de3b2b5df74482f9ec5cfeff6768d0f1533533f21d671306"),"The actual supplied partial PH system.dat has the independently recorded identity");
        GameResources files=new GameResources(RangeStorage.replay(privateFile(pack)),"DC4PHDL.exe");Profile profile=GameVersion.detect(files).profile();check(profile.id.equals("dc4ph-abb6"),"The actual progress gallery pack independently identifies PH");
        TextCodec codec=GameText.select(files,profile,"auto","");check(codec.fingerprint.equals(engine.codec.fingerprint),"The actual progress target uses the same selected font mapping as story");
        CircusResources data=new CircusResources(files,profile);SelectedSaveFile.Source source=selected("ph_cn_actual_system",bytes);Path saves=output.resolve("actual-progress-saves");
        NativeSaveImport.Preview preview=NativeSaveImport.prepareFile(data,codec,saves,source);
        check(preview.progress.source.music==5&&preview.progress.source.cg==4&&preview.progress.source.scenes==1&&preview.progress.source.completion==0,"The genuine selected source is partial progress rather than a full-CG save");
        check(!Files.exists(saves),"Cancelled/read-only preview of the actual selected document creates no destination");
        NativeProgress.Target prior=NativeSaveImport.readTarget(preview);prior.write(100,10,3);prior.write(100,120,7);prior.write(100,121,2);DesktopEngine.atomic(preview.directory.resolve("progress.dat"),prior.save());
        preview=NativeSaveImport.prepareFile(data,codec,saves,source);NativeSaveImport.Result applied=NativeSaveImport.apply(preview);NativeProgress.Target imported=NativeSaveImport.readTarget(preview);
        check(imported.read(100,10)==3&&imported.read(100,120)==7&&imported.read(100,121)==2,"Actual selected-file merge preserves unrelated phone state");
        NativeSaveImport.Result repeated=NativeSaveImport.apply(NativeSaveImport.prepareFile(data,codec,saves,selected("ph_cn_actual_renamed",bytes)));
        check(repeated.added.total==0&&repeated.backup==null,"Renamed reimport of identical actual bytes is idempotent");
        check(Arrays.equals(bytes,SelectedSaveFile.read(source,21368)),"Actual ContentResolver source bytes remain unchanged");
        String previous=System.getProperty("dc.saveRoot");DesktopDd story=engine;
        try{
            System.setProperty("dc.saveRoot",saves.toString());engine=new DesktopDd(data,codec,false);
            check(preview.progress.preview(profile.id,engine.host.state).total==0,"A cold production PH engine loads every actual imported progress flag");
            for(int n=0;n<16;n++){
                settleGallery();Set<String> available=actions(engine);if(available.contains("extra"))break;
                String chosen=null;for(String candidate:new String[]{"window","03","02"})if(available.contains(candidate)){chosen=candidate;break;}
                if(chosen==null)throw new IOException("Unresolved actual-progress startup "+available);chooseVisible(chosen);
            }
            check(actions(engine).contains("extra"),"Original title exposes Extra after actual partial-source import");
            for(String action:new String[]{"extra","cgmode","nin","cg227"}){chooseVisible(action);settleGallery();}
            String resource=engine.host.scene.slots[1].resource;check(resource.replace('\\','/').equalsIgnoreCase("bg/dc4_ev_nin02a"),"The genuine selected source naturally opens its unlocked CG227 in the original viewer");
            frame("actual-cg227");check(preview.progress.preview(profile.id,engine.host.state).total==0,"Original CG navigation preserves the actual imported progress");
            report.put("actual_progress_import",Json.obj("source_sha256",sourceHash,"source_bytes",bytes.length,"source_music",5,"source_CG",4,"source_scenes",1,"source_completion",0,"synthetic_full_source",false,"content_uri_source",true,"added",applied.added.total,"idempotent",true,"cold_persisted",true,"viewer_resource",resource,"picker_UI_tested",false));
        }finally{engine=story;if(previous==null)System.clearProperty("dc.saveRoot");else System.setProperty("dc.saveRoot",previous);}
    }
    /** Separately labeled artificial full map. It validates import capability,
     * and is never represented as the user's partial system.dat. */
    private void syntheticFullTransactions()throws Exception{
        phase="synthetic full progress transactions";byte[] full=new byte[21368];
        Arrays.fill(full,0x180,0x180+400,(byte)1);Arrays.fill(full,0x310,0x310+1200,(byte)1);Arrays.fill(full,0x7c0,0x7c0+650,(byte)1);Arrays.fill(full,0xd8+100,0xd8+113,(byte)1);
        Path root=output.resolve("synthetic-full-saves");NativeSaveImport.Preview preview=NativeSaveImport.prepareFile(engine.resources,engine.codec,root,selected("ph_cn_synthetic_full",full));
        check(preview.progress.source.music==400&&preview.progress.source.cg==1200&&preview.progress.source.scenes==650&&preview.progress.source.completion==13,"Explicitly synthetic full native map covers every reviewed PH progress bank");
        check(!Files.exists(root),"Synthetic full preview remains read-only");NativeSaveImport.apply(preview);NativeProgress.Target cold=NativeSaveImport.readTarget(preview);
        boolean all=true;for(int i=0;i<400;i++)all&=cold.read(96,i)==1;for(int i=0;i<1200;i++)all&=cold.read(97,i)==1;for(int i=0;i<650;i++)all&=cold.read(98,i)==1;for(int i=100;i<=112;i++)all&=cold.read(100,i)==1;
        check(all,"Cold persisted synthetic full map retains all music/CG/scene/completion entries");
        check(NativeSaveImport.apply(NativeSaveImport.prepareFile(engine.resources,engine.codec,root,selected("ph_cn_synthetic_repeat",full))).added.total==0,"Synthetic full map reimport is idempotent");
        report.put("synthetic_full_progress",Json.obj("synthetic_source",true,"source_sha256",Binary.sha256(full),"music",400,"CG",1200,"scenes",650,"completion",13,"cold_persisted",true));
    }
    private Map<String,Object> media()throws Exception{
        phase="optional direct MediaPlayer";if(sounds.isEmpty())throw new IOException("No original audio source collected");
        Map<String,Object> chosen=sounds.get(0);for(Map<String,Object> candidate:sounds)if(((Number)candidate.get("channel")).intValue()==0){chosen=candidate;break;}
        String resource=(String)chosen.get("resource");Xpcm sound=engine.resources.audio(resource);Path path=output.resolve(sound.codec.equals("ogg")?"media.ogg":"media.wav");try(OutputStream stream=Files.newOutputStream(path)){sound.writeTo(stream);}
        final MediaPlayer[] player=new MediaPlayer[1];final Throwable[] error=new Throwable[1];CountDownLatch ready=new CountDownLatch(1);Handler main=new Handler(Looper.getMainLooper());
        try{
            main.post(()->{try{MediaPlayer p=new MediaPlayer();player[0]=p;p.setOnPreparedListener(value->{try{value.start();}catch(Throwable failure){error[0]=failure;}finally{ready.countDown();}});p.setOnErrorListener((value,what,extra)->{error[0]=new IOException("MediaPlayer "+what+"/"+extra);ready.countDown();return true;});p.setDataSource(path.toString());p.prepareAsync();}catch(Throwable failure){error[0]=failure;ready.countDown();}});
            if(!ready.await(20,TimeUnit.SECONDS))throw new IOException("MediaPlayer prepare deadline");if(error[0]!=null)throw new IOException("Direct media smoke",error[0]);
            Thread.sleep(500);final int[] values=new int[3];CountDownLatch sampled=new CountDownLatch(1);
            main.post(()->{try{values[0]=player[0].isPlaying()?1:0;values[1]=player[0].getCurrentPosition();values[2]=player[0].getDuration();}catch(Throwable failure){error[0]=failure;}finally{sampled.countDown();}});
            if(!sampled.await(10,TimeUnit.SECONDS)||error[0]!=null)throw new IOException("MediaPlayer sample deadline/failure",error[0]);
            check(values[0]==1&&values[1]>0&&values[2]>0,"Actual Android MediaPlayer prepares and progresses original audio");
            return Json.obj("resource",resource,"playing",values[0]==1,"position_ms",values[1],"duration_ms",values[2],"scope","Direct Android MediaPlayer decoder/output probe; not RuntimeActivity media dispatch","audible_output_heard_verified",false);
        }finally{CountDownLatch released=new CountDownLatch(1);main.post(()->{try{if(player[0]!=null)player[0].release();}finally{released.countDown();}});if(!released.await(10,TimeUnit.SECONDS))throw new IOException("MediaPlayer release deadline");}
    }
    private Path privateFile(String name)throws IOException{
        Path root=getTargetContext().getFilesDir().getCanonicalFile().toPath(),path=root.resolve(Binary.safePath(name)).toRealPath();
        if(!path.startsWith(root))throw new IOException("PH audit input outside application files");return path;
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);arguments=args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();String oldSaves=System.getProperty("dc.saveRoot"),oldCache=System.getProperty("dc.cacheRoot");
        try{
            deadline=SystemClock.uptimeMillis()+360000;output=Files.createTempDirectory(getTargetContext().getFilesDir().toPath(),"ph-chinese-startup-audit-");
            System.setProperty("dc.saveRoot",output.resolve("saves").toString());System.setProperty("dc.cacheRoot",output.resolve("cache").toString());
            String pack=arguments==null?null:arguments.getString("range_pack"),exe=arguments==null?null:arguments.getString("executable"),expect=arguments==null?null:arguments.getString("expectation");if(expect==null)expect="ph-cn-workflow-expectation.json";
            if(pack==null)pack="ph-cn-workflow.pack";if(exe==null)exe="DC4PHDL.exe";
            GameResources files=new GameResources(RangeStorage.replay(privateFile(pack)),exe);Profile profile=GameVersion.detect(files).profile();
            check(profile.id.equals("dc4ph-abb6"),"Original source independently identifies PH ABB6");if(!profile.id.equals("dc4ph-abb6"))throw new IOException("Wrong PH audit profile");
            String encoding=arguments==null?"auto":arguments.getString("encoding","auto"),configuration=arguments==null?"":arguments.getString("configuration","");
            CircusResources resources=new CircusResources(files,profile);TextCodec codec=GameText.select(files,profile,encoding,configuration);check(codec.charset.equals(Binary.SJIS),"Selected PH prose codec is CP932");ExecutableData.validate(resources,codec);
            TextCodec auto=GameText.select(files,profile,"auto",""),manual=GameText.select(files,profile,"windows-31j",""),none=GameText.select(files,profile,"auto","@none");
            check(auto.fingerprint.equals(manual.fingerprint),"Automatic and explicit CP932 have the same font mapping fingerprint");
            check(none.fingerprint.equals(TextCodec.identity().fingerprint),"Explicit @none disables font substitutions");
            check(auto.apply("齣麭鞦渮").equals("沉碰渲吖")&&none.apply("齣麭鞦渮").equals("齣麭鞦渮"),"Four independently verified font aliases recover correctly and remain unchanged with @none");
            boolean localized=true;
            if(localized){check(auto.fingerprint.equals("b293c82a9b1c507f99ec11d07ff99c3f631c86f8d30ad77f1b02d405b2978b5e"),"PH font mapping fingerprint matches independently recovered2999 aliases");check(!auto.fingerprint.equals(none.fingerprint),"Automatic font recovery is explicitly distinct from @none");}
            report.put("encoding",codec.charset.name());report.put("configuration",configuration);report.put("codec_fingerprint",codec.fingerprint);report.put("unmapped_fingerprint",none.fingerprint);
            JSONArray expected=null;if(expect!=null){JSONObject manifest=new JSONObject(new String(Files.readAllBytes(privateFile(expect)),"UTF-8"));expected=manifest.getJSONArray("body_steps");check(manifest.getString("profile").equals(profile.id),"Fixture expectation profile matches");if(manifest.has("codec_fingerprint"))check(manifest.getString("codec_fingerprint").equals(codec.fingerprint),"ART selected codec fingerprint matches the independent JVM fixture");}
            report.put("scope","Production DesktopDd on ART and Android Canvas with exact original range bytes; original controls selected through shared engine, not Android touch/RuntimeActivity; media/time completion controlled; all outputs isolated");
            report.put("original_game_executed",false);report.put("library_or_shared_saves_written",false);report.put("input_kind","app-private exact-original-range-pack");report.put("expectation_kind",expected==null?"not supplied":"separate JVM script/PC/selected-codec body hashes");report.put("profile",profile.id);report.put("pack_sha256",fileHash(privateFile(pack)));
            engine=new DesktopDd(resources,codec,true);check(engine.width==1280&&engine.height==720,"Production PH backend selects1280x720");titleAndStart();
            int lines=arguments==null?74:Integer.parseInt(arguments.getString("lines","74"));check(lines==74,"The reviewed PH Chinese workflow contains exactly74 story waits");if(expected!=null)check(expected.length()>=lines,"Independent JVM oracle contains every requested wait");
            for(int n=1;n<=lines;n++){body(n,expected);if(n<lines){engine.vm().signalHost(engine.ticket(),MesVm.HostSignal.ADVANCE);settle(true);if(engine.menuWaiting())throw new IOException("Unexpected story choice before requested wait count: "+actions(engine));}}
            check(localized?cjkCodepoints>0:kanaCodepoints>0,localized?"Localized early story contains admitted CJK text":"Original early story contains correctly admitted Japanese kana");check(backgroundFrames>0&&!backgrounds.isEmpty(),"Early story actually loads original backgrounds");check(!sounds.isEmpty(),"Early flow reads original audio containers/PCM transforms");saveRestore();originalSaveLoad();actualProgressGallery();syntheticFullTransactions();
            if(arguments!=null&&"true".equals(arguments.getString("play_media")))report.put("direct_platform_media",media());
        }catch(Throwable failure){failures.add(phase+": "+failure);report.put("failure_class",failure.getClass().getName());if(engine!=null)report.put("failure_position",Json.obj("script",engine.scriptName(),"pc",engine.scriptOffset()));}
        finally{
            if(oldSaves==null)System.clearProperty("dc.saveRoot");else System.setProperty("dc.saveRoot",oldSaves);if(oldCache==null)System.clearProperty("dc.cacheRoot");else System.setProperty("dc.cacheRoot",oldCache);
            report.put("checks",checks);report.put("failures",failures);report.put("pass",failures.isEmpty());report.put("menu_steps",menuSteps);report.put("body_steps",bodySteps);report.put("audio",sounds);report.put("backgrounds",backgrounds);report.put("output",output==null?"":output.toString());
            try{if(output!=null)Files.write(output.resolve("report.json"),(Json.text(report)+"\n").getBytes("UTF-8"));}catch(IOException failure){failures.add("Writing audit report: "+failure);report.put("pass",false);}
            result.putString("stream","REPORT "+Json.text(report)+"\n");finish(failures.isEmpty()?-1:0,result);
        }
    }
}
