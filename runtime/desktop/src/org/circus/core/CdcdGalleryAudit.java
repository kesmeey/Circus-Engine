package org.circus.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** Native gallery merge followed by original menus in a fresh runtime.
 * Full maps, when requested, are explicitly synthetic and confined to audit output. */
public final class CdcdGalleryAudit {
    private static int checks;
    private static void check(boolean value,String why)throws IOException{checks++;if(!value)throw new IOException(why);}
    private static String where(DesktopLegacy e){return e.scriptName()+"@"+Integer.toHexString(e.scriptOffset());}
    private static List<String> actions(DesktopLegacy e){List<String> out=new ArrayList<>();for(DesktopEngine.Control c:e.controls())if(!c.action.isEmpty()&&!out.contains(c.action))out.add(c.action);return out;}
    private static void settle(DesktopLegacy e,boolean viewer)throws Exception{
        settle(e,viewer,false);
    }
    private static void settle(DesktopLegacy e,boolean viewer,boolean story)throws Exception{
        for(int i=0;i<10000;i++){
            e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());
            if(e.menuWaiting()||viewer&&e.waiting()&&e.host().remainingMillis()<0||story&&e.host().textWaiting&&!e.body().isEmpty())return;
            if(e.halted())throw new IOException("Unexpected gallery halt "+where(e));
            for(int ch=0;ch<6;ch++)e.audioCompleted(ch,e.audioGeneration(ch));e.mediaCompleted(e.ticket());
            e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);if(e.waiting())e.click(400,300,false);
        }throw new IOException("Gallery presentation budget");
    }
    private static Map<String,Object> state(DesktopLegacy e){return Json.obj("where",where(e),"menu_wait",e.menuWaiting(),"waiting",e.waiting(),"actions",actions(e),"background",e.host().scene.shown.slots[1],"missing_images",new ArrayList<>(e.missingImages));}
    private static void frame(DesktopLegacy e,Path out,String name)throws Exception{BufferedImage image=e.render();try{check(image.getWidth()==800&&image.getHeight()==600,"Native gallery extent");check(e.missingImages.isEmpty(),"Gallery images are available");ImageIO.write(image,"png",out.resolve(name+".png").toFile());}finally{image.flush();}}
    private static Map<String,Object> classes()throws IOException{Map<String,Object> out=new LinkedHashMap<>();for(Class<?> type:new Class<?>[]{CdcdGalleryAudit.class,NativeProgress.class,CdcdHost.class,Cdcd2Host.class,DesktopLegacy.class,PcHost.class,Profiles.class}){byte[] bytes;try(InputStream in=type.getResourceAsStream("/"+type.getName().replace('.','/')+".class")){bytes=Binary.read(in,2*1024*1024);}out.put(type.getSimpleName(),Json.obj("origin",type.getProtectionDomain().getCodeSource().getLocation().toString(),"class_sha256",Binary.sha256(bytes)));}return out;}
    private static void press(DesktopLegacy e,String action,List<Object> trace)throws Exception{
        DesktopEngine.Control c=null;for(DesktopEngine.Control candidate:e.controls())if(candidate.action.equals(action)){c=candidate;break;}
        check(c!=null,"Original gallery control absent: "+action+" at "+where(e)+" "+actions(e));int x=(c.left+c.right)/2,y=(c.top+c.bottom)/2;
        check(x>=0&&x<800&&y>=0&&y<600,"Original gallery pointer is visible");trace.add(Json.obj("where",where(e),"action",action,"pointer",new int[]{x,y}));e.pointerDown(x,y);e.pointerUp(x,y);
    }
    public static void main(String[] args)throws Exception{
        if(args.length<2)throw new IllegalArgumentException("GAME NEW_OUTPUT [--exe EXE] [--action ACTION] [--full-fixture true] [--viewer-index N] [--return true]");
        Path game=Paths.get(args[0]).toRealPath(),out=Paths.get(args[1]).toAbsolutePath().normalize();if(out.startsWith(game)||Files.exists(out))throw new IOException("Use new output outside game");Files.createDirectories(out);
        String exe="",lockedAction="",lockedPoint="";boolean full=false,empty=false,returnAfter=false,story=false;int viewer=-1,lockedIndex=-1;List<String> requested=new ArrayList<>();for(int i=2;i<args.length;i+=2){switch(args[i]){case "--exe":exe=args[i+1];break;case "--action":requested.add(args[i+1]);break;case "--full-fixture":full=Boolean.parseBoolean(args[i+1]);break;case "--empty-fixture":empty=Boolean.parseBoolean(args[i+1]);break;case "--viewer-index":viewer=Integer.parseInt(args[i+1]);break;case "--return":returnAfter=Boolean.parseBoolean(args[i+1]);break;case "--story-wait":story=Boolean.parseBoolean(args[i+1]);break;case "--locked-index":lockedIndex=Integer.parseInt(args[i+1]);break;case "--locked-action":lockedAction=args[i+1];break;case "--locked-point":lockedPoint=args[i+1];break;default:throw new IllegalArgumentException(args[i]);}}
        System.setProperty("dc.saveRoot",out.resolve("saves").toString());System.setProperty("dc.cacheRoot",out.resolve("cache").toString());RangeStorage recorded=RangeStorage.recording(new LocalGameStorage(game));Map<String,Object> report=new LinkedHashMap<>();List<Object> trace=new ArrayList<>();DesktopLegacy e=null;
        try{
            GameResources files=new GameResources(recorded,exe);Profile profile=GameVersion.detect(files).profile();check(profile.id.equals("cdcd-3963")||profile.id.equals("cdcd2-4d69"),"Independent CDCD identity");CircusResources data=new CircusResources(files,profile);TextCodec codec=GameText.detect(files,profile);ExecutableData.validate(data,codec);
            check(!(full&&empty),"Full and empty fixtures are mutually exclusive");byte[] source;if(full||empty){source=new byte[NativeProgress.fileSize(profile.id)];if(full)Arrays.fill(source,0xd4,0x6d4,(byte)1);}else {Path nativeFile=game.resolve("AdvData/SaveData/system.dat").toRealPath();check(nativeFile.startsWith(game)&&Files.size(nativeFile)==NativeProgress.fileSize(profile.id),"Explicit native source is bounded inside selected original game");source=Files.readAllBytes(nativeFile);}
            report.put("source_kind",empty?"Explicit synthetic empty native gallery map; negative control":full?"Explicit synthetic full CG/scene map; not a user full-CG save":"Authentic supplied native system.dat; not assumed fully cleared");report.put("source_sha256",Binary.sha256(source));report.put("source_bytes",source.length);Files.write(out.resolve("import-system.dat"),source);
            NativeProgress nativeProgress=NativeProgress.parse(profile.id,source);NativeProgress.Target target=new NativeProgress.Target(data,codec);NativeProgress.Summary additions=nativeProgress.apply(target);byte[] saved=target.save();DesktopEngine.atomic(DesktopEngine.mesSaveDirectory(out.resolve("saves"),data).resolve("progress.dat"),saved);
            NativeProgress.Target cold=new NativeProgress.Target(data,codec);cold.load(saved);check(nativeProgress.preview(cold).total==0,"Imported native gallery survives cold persistence");
            report.put("profile",profile.id);report.put("source_flags",nativeProgress.source.toString());report.put("added",additions.toString());report.put("execution_contract",profile.executionIdentity());
            e=new DesktopLegacy(data,codec,false);for(int i=0;i<requested.size();i++){settle(e,false);frame(e,out,"menu-"+i);press(e,requested.get(i),trace);}settle(e,viewer>=0,story);frame(e,out,"final");
            report.put("final_before_return",state(e));
            if(lockedIndex>=0){
                check(empty&&!lockedAction.isEmpty()&&!lockedPoint.isEmpty(),"Negative control has an empty import and explicit original action/point");check(e.host().read(97,lockedIndex)==0,"Negative control CG flag is initially zero");check(!actions(e).contains(lockedAction),"Original gallery does not expose a locked CG action");
                String before=where(e),bg=e.host().scene.shown.slots[1];String[] point=lockedPoint.split(",");int x=Integer.parseInt(point[0]),y=Integer.parseInt(point[1]);check(x>=0&&x<800&&y>=0&&y<600,"Negative control uses the unlocked viewer's original thumbnail coordinate");e.pointerDown(x,y);e.pointerUp(x,y);settle(e,false);frame(e,out,"locked-click");check(e.menuWaiting()&&before.equals(where(e))&&bg.equals(e.host().scene.shown.slots[1])&&e.host().read(97,lockedIndex)==0,"Same thumbnail click remains in locked original gallery with flag zero");report.put("locked_control",Json.obj("index",lockedIndex,"action",lockedAction,"pointer",new int[]{x,y},"after",state(e)));
            }
            if(story){check(!e.menuWaiting()&&e.host().textWaiting&&!e.body().isEmpty(),"Imported original scene entry reaches actual story prose");report.put("scene_body_sha256",Binary.sha256(e.body().getBytes("UTF-8")));report.put("scene_body_length",e.body().length());}
            if(viewer>=0){String expected=data.named("images",viewer);check(expected.equalsIgnoreCase(e.host().scene.shown.slots[1]),"Original gallery actually opens imported image index"+viewer+" expected="+expected+" actual="+e.host().scene.shown.slots[1]);check(!e.menuWaiting()&&e.waiting(),"Actual CG viewer owns native input wait");report.put("viewer_index",viewer);report.put("viewer_resource",expected);
                if(returnAfter){e.click(400,300,true);settle(e,false);frame(e,out,"returned");check(e.menuWaiting(),"Right click returns to original gallery list");report.put("after_return",state(e));}
            }
            check(e.missingImages.isEmpty(),"All rendered original gallery images exist");report.put("pass",true);
        }catch(Throwable error){report.put("pass",false);report.put("error",error.toString());throw error;}
        finally{report.put("checks",checks);report.put("actions",trace);report.put("class_evidence",classes());report.put("original_exe_executed",false);report.put("original_directory_written",false);report.put("media_completion_simulated",true);if(e!=null)report.put("last",state(e));recorded.write(out.resolve("gallery-original.pack"));Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes("UTF-8"));}
    }
}
