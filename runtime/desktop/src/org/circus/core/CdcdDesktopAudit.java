package org.circus.core;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Original CDCD menus and prose, production presentation, isolated portable saves.
 * Range packs are private test inputs and must never be shipped with the player. */
public final class CdcdDesktopAudit {
    private static int checks;
    private static void check(boolean ok,String message)throws IOException{checks++;if(!ok)throw new IOException(message);}
    private static String pixels(BufferedImage image){int[] p=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());ByteBuffer b=ByteBuffer.allocate(p.length*4);for(int x:p)b.putInt(x);return Binary.sha256(b.array());}
    private static List<String> actions(DesktopEngine e){List<String> result=new ArrayList<>();for(DesktopEngine.Control c:e.controls())if(!c.action.isEmpty()&&!result.contains(c.action))result.add(c.action);return result;}
    private static String where(DesktopEngine e){return e.scriptName()+"@"+Integer.toHexString(e.scriptOffset());}
    private static void media(DesktopEngine e)throws Exception{for(int n=0;n<6;n++)e.audioCompleted(n,e.audioGeneration(n));e.mediaCompleted(e.ticket());}
    private static Object frame(DesktopEngine e,Path output,String name)throws Exception{
        BufferedImage b=e.render();try{check(b.getWidth()==800&&b.getHeight()==600,"Original CDCD canvas is 800x600");ImageIO.write(b,"png",output.resolve(name+".png").toFile());return Json.obj("file",name+".png","pixels_sha256",pixels(b),"missing_images",new ArrayList<>(e.missingImages),"body_length",e.body().length(),"where",where(e));}finally{b.flush();}
    }
    private static void press(DesktopEngine e,String action,List<Object> trace)throws Exception{
        DesktopEngine.Control target=null;for(DesktopEngine.Control c:e.controls())if(c.action.equals(action)){target=c;break;}
        check(target!=null,"Requested original control absent: "+action+" at "+where(e)+" "+actions(e));
        int x=(target.left+target.right)/2,y=(target.top+target.bottom)/2;
        check(x>=0&&x<e.width&&y>=0&&y<e.height,"Original control is on screen");
        trace.add(Json.obj("where",where(e),"action",action,"pointer",new int[]{x,y},"available",actions(e)));
        e.pointerDown(x,y);e.pointerUp(x,y);
    }
    public static void main(String[] args)throws Exception{
        if(args.length<2)throw new IllegalArgumentException("CdcdDesktopAudit GAME NEW_OUTPUT [--exe EXE] [--lines N] [--action ACTION] [--story-action ACTION] [--discover true]");
        Path game=Paths.get(args[0]).toRealPath(),out=Paths.get(args[1]).toAbsolutePath().normalize();
        if(out.startsWith(game)||Files.exists(out))throw new IOException("Use a new output directory outside the game");Files.createDirectories(out);
        String exe="";int target=30;boolean discover=false;List<String> startup=new ArrayList<>(),story=new ArrayList<>();
        for(int i=2;i<args.length;i+=2){if(i+1==args.length)throw new IllegalArgumentException("Missing option value");switch(args[i]){case "--exe":exe=args[i+1];break;case "--lines":target=Integer.parseInt(args[i+1]);break;case "--action":startup.add(args[i+1]);break;case "--story-action":story.add(args[i+1]);break;case "--discover":discover=Boolean.parseBoolean(args[i+1]);break;default:throw new IllegalArgumentException(args[i]);}}
        System.setProperty("dc.saveRoot",out.resolve("saves").toString());System.setProperty("dc.cacheRoot",out.resolve("cache").toString());
        RangeStorage recorded=RangeStorage.recording(new LocalGameStorage(game));GameResources files=new GameResources(recorded,exe);
        Map<String,Object> report=new LinkedHashMap<>();List<Object> menus=new ArrayList<>(),bodies=new ArrayList<>(),frames=new ArrayList<>(),audio=new ArrayList<>();
        Set<String> seenAudio=new HashSet<>();DesktopLegacy e=null;int at=0,lines=0;String last="";
        try{
            Profile profile=GameVersion.detect(files).profile();CircusResources data=new CircusResources(files,profile);TextCodec codec=GameText.detect(files,profile);ExecutableData.validate(data,codec);
            check(profile.id.equals("cdcd-3963")||profile.id.equals("cdcd2-4d69"),"Independent CDCD profile");
            e=new DesktopLegacy(data,codec,false);report.put("profile",profile.id);report.put("encoding",codec.charset.name());report.put("execution_contract",profile.executionIdentity());
            for(int step=0;step<100000;step++){
                e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());
                for(int ch=0;ch<6;ch++){String ref=e.audio(ch);if(ref!=null&&!ref.isEmpty()&&seenAudio.add(ref)){Xpcm decoded=data.audio(ref);audio.add(Json.obj("channel",ch,"resource",ref,"decoded_bytes",decoded.payload.length,"rate",decoded.sampleRate));}}
                if(e.menuWaiting()){
                    // Pointer hover is external input, not part of a portable
                    // checkpoint. Compare both fresh presentations with it outside.
                    e.hover(-1,-1);
                    frames.add(frame(e,out,"menu-"+menus.size()));
                    byte[] saved=e.snapshot();String before=where(e);BufferedImage prior=e.render();String wanted=pixels(prior);prior.flush();
                    DesktopLegacy cold=new DesktopLegacy(data,codec,false);cold.restore(saved);BufferedImage after=cold.render();
                    try{check(before.equals(where(cold))&&wanted.equals(pixels(after)),"Original menu cold restore retains PC and every pixel");}finally{after.flush();}
                    if(at<startup.size()){press(e,startup.get(at++),menus);continue;}
                    report.put("unresolved_menu",Json.obj("where",where(e),"actions",actions(e)));
                    if(discover)break;throw new IOException("Supply original menu action at "+where(e)+" "+actions(e));
                }
                if(e.host().textWaiting&&!e.body().isEmpty()&&!where(e).equals(last)){
                    e.hover(-1,-1);
                    last=where(e);lines++;check(e.body().indexOf('\ufffd')<0,"Displayed prose has no replacement character");
                    bodies.add(Json.obj("where",last,"body_sha256",Binary.sha256(e.body().getBytes(StandardCharsets.UTF_8)),"length",e.body().length(),"actor_visible",e.actorVisible()));
                    if(lines==1||lines==target)frames.add(frame(e,out,"body-"+lines));
                    if(lines>=target){
                        for(String action:story){press(e,action,menus);e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());frames.add(frame(e,out,"story-action-"+menus.size()));}
                        if(!story.isEmpty())break;
                        byte[] saved=e.snapshot();String before=where(e),body=e.body();BufferedImage prior=e.render();String priorPixels=pixels(prior);prior.flush();
                        Files.write(out.resolve("portable.sav"),saved);e.persist();DesktopLegacy restored=new DesktopLegacy(data,codec,false);restored.restore(saved);
                        check(before.equals(where(restored))&&body.equals(restored.body()),"Cold portable restore retains script, PC and full body");BufferedImage next=restored.render();try{check(priorPixels.equals(pixels(next)),"Cold portable restore matches every presentation pixel");}finally{next.flush();}
                        e.tick(37);restored.tick(37);check(where(e).equals(where(restored))&&e.body().equals(restored.body()),"Cold restored continuation agrees after presentation time");
                        report.put("cold_restore",true);break;
                    }
                }
                media(e);e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);
                if(e.waiting())e.click(400,300,false);
                if(e.halted())throw new IOException("Unexpected halt "+where(e));
                if(step==99999)throw new IOException("Startup budget exhausted");
            }
            check(at==startup.size(),"All requested original actions consumed");check(discover||lines>=target,"Requested stable body waits reached");
            check(e.missingImages.isEmpty(),"No missing images in rendered original screens");report.put("pass",true);
        }catch(Exception failure){report.put("pass",false);report.put("error",failure.toString());throw failure;}
        finally{
            report.put("checks",checks);report.put("lines",lines);report.put("menus",menus);report.put("bodies",bodies);report.put("frames",frames);report.put("audio",audio);
            report.put("original_exe_launched",false);report.put("original_directory_written",false);report.put("media_completion_simulated",true);
            if(e!=null){report.put("last",where(e));report.put("current_actions",actions(e));report.put("loaded_images",e.loadedImages);report.put("missing_images",e.missingImages);}
            recorded.write(out.resolve("original.pack"));Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes(StandardCharsets.UTF_8));
            System.out.println(Json.text(Json.obj("pass",report.get("pass"),"checks",checks,"lines",lines,"output",out.toString())));
        }
    }
}
