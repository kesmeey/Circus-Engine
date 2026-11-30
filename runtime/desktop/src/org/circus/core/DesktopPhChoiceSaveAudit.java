package org.circus.core;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Real PH pending-choice save/load. Original files stay read-only; outputs are isolated. */
public final class DesktopPhChoiceSaveAudit {
    private static int checks;
    private static void check(boolean value,String why)throws IOException{checks++;if(!value)throw new IOException(why);}
    private static String hash(String value){return Binary.sha256(value.getBytes(StandardCharsets.UTF_8));}
    private static List<String> actions(DesktopDd e){List<String> out=new ArrayList<>();for(DesktopEngine.Control c:e.controls())if(!c.action.isEmpty())out.add(c.action);return out;}
    private static void media(DesktopDd e)throws Exception{for(int ch=0;ch<6;ch++)if(e.audioActive(ch)&&!e.audioLoop(ch))e.audioCompleted(ch,e.audioGeneration(ch));if(!e.movie().isEmpty())e.mediaCompleted(e.ticket());}
    private static void settle(DesktopDd e)throws Exception{
        for(int n=0;n<10000;n++){
            media(e);e.tick(1000);
            if(e.menuWaiting()){if(e.host.ui.waiting)e.tick(400);return;}
            if(e.textWaiting())return;
            if(e.halted())throw new IOException("Unexpected script halt");
            if(e.host.remainingMillis()<0)e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);
        }throw new IOException("PH presentation did not settle");
    }
    private static void choose(DesktopDd e,String action,List<Object> menus)throws Exception{
        check(actions(e).contains(action),"Original PH control is available: "+action);
        for(DesktopEngine.Control c:e.controls())if(c.action.equals(action)){
            int x=(c.left+c.right)/2,y=(c.top+c.bottom)/2;
            check(x>=0&&x<1280&&y>=0&&y<720,"Original PH control has settled on-screen: "+action);
            menus.add(Json.obj("script",e.scriptName(),"pc",e.scriptOffset(),"action",action,"pointer",new int[]{x,y}));
            e.pointerDown(x,y);e.pointerUp(x,y);settle(e);return;
        }throw new IOException("Missing PH control "+action);
    }
    private static List<Object> candidates(DesktopDd e){List<Object> out=new ArrayList<>();for(Dc3Host.Choice c:e.host.choices())out.add(Json.obj("label_hex",Binary.hex(c.label()),"caption_sha256",hash(c.caption)));return out;}
    private static String variables(DesktopDd e)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();e.vm().variables.save(new DataOutputStream(b));return Binary.sha256(b.toByteArray());}
    private static String frame(DesktopDd e,Path out,String name)throws Exception{
        e.hover(-100,-100);BufferedImage image=e.render();try{
            check(image.getWidth()==1280&&image.getHeight()==720,"Native PH frame dimensions");
            check(e.missingImages.isEmpty(),"Every requested PH frame resource exists");
            if(out!=null)ImageIO.write(image,"png",out.resolve(name+".png").toFile());
            int[] pixels=image.getRGB(0,0,1280,720,null,0,1280);ByteBuffer b=ByteBuffer.allocate(pixels.length*4);for(int p:pixels)b.putInt(p);return Binary.sha256(b.array());
        }finally{image.flush();}
    }
    private static Map<String,Object> pending(DesktopDd e)throws IOException{return Json.obj("script",e.scriptName(),"pc",e.scriptOffset(),"status",e.vm().status().name(),"choices",candidates(e),"ordinary_variables_sha256",variables(e),"selected_index99_245",e.host.read(99,245));}
    private static void samePending(DesktopDd e,Map<String,Object> expected,String phase)throws IOException{
        check(e.host.choosing()&&e.vm().status()==MesVm.Status.WAIT_CHOICE,"Choice is still pending after "+phase);
        check(Json.text(pending(e)).equals(Json.text(expected)),"Original labels, captions, script, PC, variables and selection index survive "+phase);
    }
    private static List<Object> following(DesktopDd e,int choice,int count,List<Object> menus)throws Exception{
        choose(e,"@choice:"+choice,menus);List<Object> steps=new ArrayList<>();
        for(int n=0;n<count;n++){
            check(e.textWaiting(),"Original choice leads to a stable story body");
            e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);
            steps.add(Json.obj("script",e.scriptName(),"pc",e.scriptOffset(),"body_sha256",hash(e.body()),"ordinary_variables_sha256",variables(e)));
            if(n+1<count){e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);settle(e);}
        }return steps;
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=2)throw new IllegalArgumentException("DesktopPhChoiceSaveAudit GAME OUTPUT");
        checks=0;Path game=Paths.get(args[0]).toRealPath(),out=DesktopRouteAudit.outputOutsideGame(game,args[1]);
        System.setProperty("dc.saveRoot",out.resolve("saves").toString());System.setProperty("dc.cacheRoot",out.resolve("cache").toString());
        List<Object> menus=new ArrayList<>(),branches=new ArrayList<>();Map<String,Object> report=Json.obj("scope","Original PH first choice, original right-click menu Save/Load, cold file restore and unmodified candidate continuations. Time/media controlled; no native EXE execution or original save writes.","original_exe_executed",false,"original_game_directory_written",false,"media_completion_simulated",true,"menus",menus,"branches",branches);
        try(DesktopRuntime runtime=new DesktopRuntime(game,true,"DC4PHDL.exe")){
            check(runtime.engine instanceof DesktopDd,"PH uses its independent DD presentation binding");DesktopDd e=(DesktopDd)runtime.engine;
            check(e.host instanceof Dc4Host&&e.resources.profileId.equals("dc4ph-abb6"),"Only the reviewed PH host is tested");
            int lines=0;for(int n=0;;n++){
                if(n>100000)throw new IOException("No original PH choice in bounded first-story flow");
                settle(e);if(e.host.choosing())break;
                if(e.host.ui.waiting){String selected=null;for(String candidate:new String[]{"window","03","sce_start","start"})if(actions(e).contains(candidate)){selected=candidate;break;}if(selected==null)throw new IOException("Unexpected startup menu "+actions(e));choose(e,selected,menus);}
                if(e.textWaiting()){lines++;e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);}
            }
            report.put("story_waits_before_first_choice",lines);report.put("codec_fingerprint",e.codec.fingerprint);report.put("profile",e.resources.profileId);
            Map<String,Object> expected=pending(e);report.put("pending_choice",expected);int choices=e.host.choices().size();check(choices>1,"Real PH choice has multiple original candidates");
            String before=frame(e,out,"choice-before");byte[] snapshot=e.snapshot();Path direct=out.resolve("choice-before.sav");e.save(direct);
            e.click(0,0,true);settle(e);check(e.scriptName().equalsIgnoreCase("ADVMENU")&&!e.host.choosing(),"Right-click opens the original system menu without painting choices over it");frame(e,out,"choice-system-menu");
            choose(e,"return",menus);samePending(e,expected,"cancelled system menu");check(before.equals(frame(e,out,"choice-after-cancel")),"Cancelled menu restores every pending-choice frame pixel");
            e.click(0,0,true);settle(e);choose(e,"save",menus);frame(e,out,"choice-save-menu");
            int originalSlot=e.host.gridSlot(0);Path slot=e.saveDirectory.resolve("slot-"+originalSlot+".sav");check(!Files.exists(slot),"The first original user slot is initially empty");
            choose(e,"@slot:0",menus);choose(e,":y",menus);check(Files.isRegularFile(slot),"Original Save creates exactly the selected user slot without advancing the choice");
            check(DesktopSave.decode(Files.readAllBytes(slot)).state.length>0,"Original slot contains a complete portable checkpoint");
            choose(e,"gomenu02",menus);choose(e,"@slot:0",menus);choose(e,":y",menus);samePending(e,expected,"original Save/Load roundtrip");check(before.equals(frame(e,out,"choice-after-native-load")),"Original Load restores every pending-choice pixel");
            report.put("original_slot",Json.obj("filename",slot.getFileName().toString(),"bytes",Files.size(slot),"sha256",Binary.sha256(Files.readAllBytes(slot))));
            report.put("choice_pixel_sha256",before);
            for(int index=0;index<choices;index++){
                e.restore(snapshot);List<Object> original=following(e,index,12,menus);
                try(DesktopRuntime reopened=new DesktopRuntime(game,true,"DC4PHDL.exe")){
                    DesktopDd cold=(DesktopDd)reopened.engine;cold.restore(slot);samePending(cold,expected,"new-engine file restore");check(before.equals(frame(cold,index==0?out:null,"choice-after-cold")),"Cold file restore retains every pending-choice pixel");
                    List<Object> loaded=following(cold,index,12,menus);check(Json.text(original).equals(Json.text(loaded)),"Restored candidate produces identical next twelve original story waits: "+index);
                    branches.add(Json.obj("choice_index",index,"stable_story_waits_compared",12,"continuation_sha256",hash(Json.text(loaded)),"pass",true));
                }
            }
            report.put("pending_file",Json.obj("file",direct.getFileName().toString(),"bytes",Files.size(direct),"sha256",Binary.sha256(Files.readAllBytes(direct))));report.put("missing_images",e.missingImages);report.put("checks",checks);report.put("pass",true);
            Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes(StandardCharsets.UTF_8));System.out.println("PASS PH choice save "+checks+" checks; "+choices+" candidates, original menus and cold continuation");
        }catch(Throwable failure){report.put("checks",checks);report.put("pass",false);report.put("failure",failure.toString());Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes(StandardCharsets.UTF_8));throw failure;}
    }
}
