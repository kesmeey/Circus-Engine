package org.circus.runtime;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import org.circus.core.*;
import org.circus.graphics.BufferedImage;

/** Original CDCD input/raster audit on ART. Private packs are not APK assets.
 * Media completion is controlled here; this does not exercise SAF or Activity audio. */
public final class CdcdStartupInstrumentation extends Instrumentation {
    private Bundle args;private int checks;private Path output;
    private final List<String> failures=new ArrayList<>();
    private final List<Object> bodySteps=new ArrayList<>(),menuSteps=new ArrayList<>(),audioSteps=new ArrayList<>();
    private void check(boolean ok,String why)throws IOException{checks++;if(!ok){failures.add(why);throw new IOException(why);}}
    private static String where(DesktopEngine e){return e.scriptName()+"@"+Integer.toHexString(e.scriptOffset());}
    private static String pixels(BufferedImage image){int[] p=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());ByteBuffer b=ByteBuffer.allocate(p.length*4);for(int v:p)b.putInt(v);return Binary.sha256(b.array());}
    private Path input(String key)throws IOException{
        String name=args.getString(key);if(name==null)throw new IOException("Missing "+key);
        Path root=getTargetContext().getFilesDir().getCanonicalFile().toPath(),path=root.resolve(Binary.safePath(name)).toRealPath();
        if(!path.startsWith(root)||!Files.isRegularFile(path))throw new IOException("Audit input outside app files");return path;
    }
    private void frame(DesktopEngine e,String name)throws Exception{
        BufferedImage image=e.render();try{
            check(image.getWidth()==800&&image.getHeight()==600,"Native CDCD Canvas extent800x600: "+name);
            check(e.missingImages.isEmpty(),"Original CDCD screen has all requested images: "+name);
            try(OutputStream png=Files.newOutputStream(output.resolve(name+".png"))){org.circus.graphics.ImageIO.write(image,"png",png);}
        }finally{image.flush();}
    }
    private void press(DesktopLegacy e,JSONObject expected)throws Exception{
        String action=expected.getString("action");DesktopEngine.Control target=null;
        for(DesktopEngine.Control c:e.controls())if(c.action.equals(action)){target=c;break;}
        check(target!=null,"Original pointer action exists: "+action);
        int x=(target.left+target.right)/2,y=(target.top+target.bottom)/2;
        check(x>=0&&x<e.width&&y>=0&&y<e.height,"Settled original pointer lies inside Canvas");
        JSONArray point=expected.getJSONArray("pointer");
        check(expected.getString("where").equals(where(e))&&point.getInt(0)==x&&point.getInt(1)==y,"ART original menu position/pointer matches JVM: "+action);
        menuSteps.add(Json.obj("where",where(e),"action",action,"pointer",new int[]{x,y}));e.pointerDown(x,y);e.pointerUp(x,y);
    }
    private Map<String,Object> progressImport(CircusResources data,TextCodec codec)throws Exception{
        // Reuse the already registered read-only audit DocumentsProvider. The
        // format fixture is synthetic and explicitly independent of game assets.
        String id=data.profileId;byte[] nativeBytes=new byte[NativeProgress.fileSize(id)];Arrays.fill(nativeBytes,(byte)255);
        Arrays.fill(nativeBytes,0xd4,0x2d4,(byte)1);Arrays.fill(nativeBytes,0x2d4,0x6d4,(byte)1);
        if(id.equals("cdcd-3963")){nativeBytes[0xd4]=2;nativeBytes[0x2d3]=(byte)255;nativeBytes[0x2d4]=(byte)128;nativeBytes[0x6d3]=(byte)255;}
        android.net.Uri uri=Dc4ProgressImportInstrumentation.Documents.publish(id.replace('-','_'),nativeBytes);
        SelectedSaveFile.Source source=SelectedSaveFile.open(getTargetContext().getContentResolver(),uri);
        check(Arrays.equals(SelectedSaveFile.read(source,nativeBytes.length),nativeBytes),"Real ContentResolver/PFD reads renamed original-format progress of the current game size");
        Path root=output.resolve("native-import");NativeProgress.Target existing=new NativeProgress.Target(data,codec);existing.write(100,85,5);existing.write(100,70,3);existing.write(97,3,1);byte[] before=existing.save();
        Path directory=DesktopEngine.mesSaveDirectory(root,data),progress=directory.resolve("progress.dat"),slot=directory.resolve("slot-017.sav");byte[] slotBytes={67,86,83,50,1,2,3,4};
        DesktopEngine.atomic(progress,before);DesktopEngine.atomic(slot,slotBytes);
        NativeSaveImport.Preview preview=NativeSaveImport.prepareFile(data,codec,root,source);check(preview.additions.cg==511&&preview.additions.scenes==1024,"Selected CDCD native map previews every gallery boundary without replacing existing flags");
        NativeSaveImport.Result applied=NativeSaveImport.apply(preview);check(applied.backup!=null&&Arrays.equals(Files.readAllBytes(applied.backup),before),"Shipping selected-file import creates an exact backup of prior progress");
        NativeProgress.Target cold=NativeSaveImport.readTarget(preview);boolean flags=true;for(int n=0;n<512;n++)flags&=cold.read(97,n)==1;for(int n=0;n<1024;n++)flags&=cold.read(98,n)==1;
        check(flags&&cold.read(100,85)==5,"Cold imported target contains all CG/scene flags and retains unrelated local state");
        check(cold.read(100,70)==3,"Startup state70 is retained locally and excluded from gallery import");
        check(Arrays.equals(slotBytes,Files.readAllBytes(slot)),"Existing story-slot bytes remain untouched by system-progress merge");
        byte[] merged=Files.readAllBytes(progress);NativeSaveImport.Result repeated=NativeSaveImport.apply(NativeSaveImport.prepareFile(data,codec,root,source));
        check(repeated.backup==null&&repeated.added.total==0&&Arrays.equals(merged,Files.readAllBytes(progress)),"Repeating selected native progress is idempotent");
        android.net.Uri invalid=Dc4ProgressImportInstrumentation.Documents.publish(id.replace('-','_')+"_short",Arrays.copyOf(nativeBytes,nativeBytes.length-1));boolean rejected=false;
        try{NativeSaveImport.prepareFile(data,codec,output.resolve("rejected-import"),SelectedSaveFile.open(getTargetContext().getContentResolver(),invalid));}catch(IOException expected){rejected=true;}
        check(rejected&&!Files.exists(output.resolve("rejected-import")),"Truncated native format is rejected before creating destination state");
        if(id.equals("cdcd2-4d69"))for(int offset:new int[]{0xd4,0x2d4}){
            byte[] bad=nativeBytes.clone();bad[offset]=2;android.net.Uri badUri=Dc4ProgressImportInstrumentation.Documents.publish("cdcd2_bad_"+offset,bad);boolean badRejected=false;
            try{NativeSaveImport.prepareFile(data,codec,output.resolve("rejected-flag-"+offset),SelectedSaveFile.open(getTargetContext().getContentResolver(),badUri));}catch(IOException expected){badRejected=true;}
            check(badRejected&&!Files.exists(output.resolve("rejected-flag-"+offset)),"CDCD2 rejects gallery bytes that do not match its exact==1 native gates");
        }
        return Json.obj("source_kind","Synthetic full native gallery map through real read-only ContentResolver/PFD; not a user full-CG save","bytes",nativeBytes.length,"cg",512,"scenes",1024,"completion_fields",0,"backup_verified",true,"story_slot_bytes_preserved",true,"idempotent",true);
    }
    private Map<String,Object> run()throws Exception{
        Path pack=input("range_pack"),expectedFile=input("expectation");JSONObject expected=new JSONObject(new String(Files.readAllBytes(expectedFile),"UTF-8"));
        check(expected.getBoolean("pass")&&expected.getBoolean("cold_restore"),"JVM expectation completed genuine startup and cold restore");
        JSONArray menus=expected.getJSONArray("menus"),bodies=expected.getJSONArray("bodies");
        check(bodies.length()>=30,"Original JVM expectation contains at least30 stable body waits");
        GameResources files=new GameResources(RangeStorage.replay(pack),args.getString("executable"));Profile profile=GameVersion.detect(files).profile();
        check(profile.id.equals(expected.getString("profile"))&&(profile.id.equals("cdcd-3963")||profile.id.equals("cdcd2-4d69")),"Read-only original collection selects independent CDCD version");
        CircusResources data=new CircusResources(files,profile);TextCodec codec=GameText.select(files,profile,"auto","@none");ExecutableData.validate(data,codec);
        check(codec.charset.equals(Charset.forName(expected.getString("encoding"))),"ART automatic prose encoding matches reviewed source");
        System.setProperty("dc.saveRoot",output.resolve("saves").toString());System.setProperty("dc.cacheRoot",output.resolve("cache").toString());
        DesktopLegacy e=new DesktopLegacy(data,codec,false);Set<String> seenAudio=new HashSet<>();int at=0,lines=0;String last="";long deadline=SystemClock.uptimeMillis()+240000;
        for(int step=0;step<100000;step++){
            check(SystemClock.uptimeMillis()<deadline,"Bounded CDCD presentation audit");e.tick(1000);
            if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());
            for(int channel=0;channel<6;channel++){
                String ref=e.audio(channel);if(ref!=null&&!ref.isEmpty()&&seenAudio.add(ref)){
                    Xpcm decoded=data.audio(ref);check(decoded.payload.length>0,"Original CDCD audio decodes: "+ref);
                    audioSteps.add(Json.obj("channel",channel,"resource",ref,"bytes",decoded.payload.length,"sample_rate",decoded.sampleRate));
                }
            }
            if(e.menuWaiting()){
                // A physical pointer is external input, not portable game state.
                // Match the JVM audit's neutral pointer before capture/replay.
                e.hover(-1,-1);
                check(at<menus.length(),"No additional unresolved original menu");frame(e,"menu-"+at);press(e,menus.getJSONObject(at++));continue;
            }
            if(e.host().textWaiting&&!e.body().isEmpty()&&!where(e).equals(last)){
                e.hover(-1,-1);
                last=where(e);check(lines<bodies.length(),"ART body wait is bounded by JVM expectation");JSONObject wanted=bodies.getJSONObject(lines++);
                String bodyHash=Binary.sha256(e.body().getBytes("UTF-8"));
                check(e.body().indexOf('\ufffd')<0,"Original prose has no replacement glyphs");
                check(wanted.getString("where").equals(last)&&wanted.getString("body_sha256").equals(bodyHash),"ART script/PC/body matches independent JVM wait "+lines);
                bodySteps.add(Json.obj("where",last,"body_sha256",bodyHash,"length",e.body().length(),"actor_visible",e.actorVisible()));
                if(lines==1||lines==bodies.length())frame(e,"body-"+lines);
                if(lines==bodies.length()){
                    byte[] saved=e.snapshot();String priorBody=e.body(),priorWhere=where(e);BufferedImage image=e.render();String hash=pixels(image);image.flush();e.persist();
                    Files.write(output.resolve("portable.sav"),saved);DesktopLegacy cold=new DesktopLegacy(data,codec,false);cold.restore(saved);
                    check(priorWhere.equals(where(cold))&&priorBody.equals(cold.body()),"Portable cold restore retains complete original prose and PC");
                    image=cold.render();try{check(hash.equals(pixels(image)),"Portable cold restore matches every Canvas pixel");}finally{image.flush();}
                    e.tick(37);cold.tick(37);check(where(e).equals(where(cold))&&e.body().equals(cold.body()),"Cold restored presentation continues consistently after37ms");break;
                }
            }
            for(int channel=0;channel<6;channel++)e.audioCompleted(channel,e.audioGeneration(channel));e.mediaCompleted(e.ticket());
            e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);if(e.waiting())e.click(400,300,false);
            if(e.halted())throw new IOException("Unexpected CDCD halt "+where(e));
        }
        check(lines==bodies.length()&&at==menus.length(),"All JVM original menus and stable body waits replayed");check(e.missingImages.isEmpty(),"No requested CDCD image missing");
        Map<String,Object> imported=progressImport(data,codec);
        return Json.obj("scope","Shipping shared DesktopLegacy/Android Canvas, exact read-only original range pack; original EXE never executed; isolated save/cold restore; controlled media completion. SAF, RuntimeActivity touch/lifecycle and audible output are not covered.","profile",profile.id,"encoding",codec.charset.name(),"execution_contract",profile.executionIdentity(),"lines",lines,"menus",menuSteps,"bodies",bodySteps,"audio",audioSteps,"cold_restore",true,"progress_import",imported,"original_exe_executed",false,"phone_touched",false,"checks",checks,"failures",failures,"pass",failures.isEmpty(),"output",output.toString());
    }
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        output=Files.createTempDirectory(getTargetContext().getFilesDir().toPath(),"cdcd-startup-");Map<String,Object> report=run();Files.write(output.resolve("report.json"),(Json.text(report)+"\n").getBytes("UTF-8"));result.putString("stream","REPORT "+Json.text(report)+"\n");finish(-1,result);
    }catch(Throwable e){StringWriter stack=new StringWriter();e.printStackTrace(new PrintWriter(stack));result.putString("stream","FAIL "+e+"\n"+stack);finish(0,result);}}
}
