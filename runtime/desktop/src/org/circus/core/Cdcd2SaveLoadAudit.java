package org.circus.core;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;

/** Actual original CDCD2 SAVE/LOAD controls and isolated portable slot persistence. */
public final class Cdcd2SaveLoadAudit {
    private static int checks;
    private static List<String> actions(DesktopEngine e){List<String> a=new ArrayList<>();for(DesktopEngine.Control c:e.controls())a.add(c.action);return a;}
    private static void require(boolean ok,String message)throws IOException{checks++;if(!ok)throw new IOException(message);}
    private static void media(DesktopEngine e)throws Exception{for(int ch=0;ch<6;ch++)e.audioCompleted(ch,e.audioGeneration(ch));e.mediaCompleted(e.ticket());}
    private static void tick(DesktopEngine e)throws Exception{e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());media(e);e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);}
    private static void menu(DesktopEngine e)throws Exception{for(int i=0;i<10000;i++){tick(e);if(e.menuWaiting())return;if(e.waiting())e.click(400,300,false);}throw new IOException("CDCD2 menu wait exhausted");}
    private static void press(DesktopEngine e,String action,List<Object> trace)throws Exception{
        DesktopEngine.Control target=null;for(DesktopEngine.Control c:e.controls())if(c.action.equals(action)){target=c;break;}
        require(target!=null,"CDCD2 original action absent "+action+" at "+e.scriptName()+" "+actions(e));int x=(target.left+target.right)/2,y=(target.top+target.bottom)/2;
        trace.add(Json.obj("script",e.scriptName(),"pc",e.scriptOffset(),"action",action,"pointer",new int[]{x,y}));e.pointerDown(x,y);e.pointerUp(x,y);
    }
    public static void main(String[] args)throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("Cdcd2SaveLoadAudit GAME NEW_OUTPUT");Path game=Paths.get(args[0]).toRealPath(),out=Paths.get(args[1]).toAbsolutePath().normalize();if(out.startsWith(game)||Files.exists(out))throw new IOException("Use new isolated output");Files.createDirectories(out);System.setProperty("dc.saveRoot",out.resolve("saves").toString());System.setProperty("dc.cacheRoot",out.resolve("cache").toString());
        Map<String,Object> report=new LinkedHashMap<>();List<Object> trace=new ArrayList<>();DesktopLegacy e=null;
        try(DesktopRuntime app=new DesktopRuntime(game,false,"CDCD2.exe")){
            e=(DesktopLegacy)app.engine;String[] startup={"win","start","dc2","go_dc2"};int next=0,lines=0;String last="";
            for(int step=0;step<100000;step++){
                tick(e);if(e.menuWaiting()){require(next<startup.length,"Unexpected story startup menu "+actions(e));press(e,startup[next++],trace);continue;}
                if(e.host().textWaiting&&!e.body().isEmpty()){
                    String site=e.scriptName()+"@"+e.scriptOffset();if(!site.equals(last)){last=site;lines++;}if(lines==30)break;
                }
                if(e.waiting())e.click(400,300,false);
            }
            require(lines==30,"Real CDCD2 story30 lines");String script=e.scriptName(),body=e.body();int pc=e.scriptOffset(),context=e.vm().variables.read(0,6);ImageIO.write(e.render(),"png",out.resolve("story-before.png").toFile());
            press(e,":o",trace);menu(e);report.put("option_actions",actions(e));ImageIO.write(e.render(),"png",out.resolve("option.png").toFile());press(e,"return",trace);
            for(int i=0;i<10000;i++){tick(e);if(e.host().textWaiting&&!e.session.inSystem())break;}
            require(script.equals(e.scriptName())&&pc==e.scriptOffset()&&body.equals(e.body()),"Native :o OPTION returns unchanged story");
            e.click(400,300,true);menu(e);ImageIO.write(e.render(),"png",out.resolve("system-menu.png").toFile());report.put("system_actions",actions(e));
            press(e,"save",trace);menu(e);ImageIO.write(e.render(),"png",out.resolve("save-page.png").toFile());report.put("save_actions",actions(e));
            press(e,"@slot:2",trace);menu(e);report.put("save_confirm_actions",actions(e));if(actions(e).contains("icon5")){press(e,"icon5",trace);menu(e);report.put("after_icon_actions",actions(e));}press(e,actions(e).contains("dosave")?"dosave":":y",trace);
            for(int i=0;i<10000&&(!e.host().textWaiting||e.session.inSystem());i++){tick(e);if(e.host().textWaiting&&!e.session.inSystem())break;if(e.menuWaiting()&&actions(e).contains("return"))press(e,"return",trace);else if(e.waiting()&&!e.menuWaiting())e.click(400,300,false);}
            require(e.host().textWaiting&&!e.session.inSystem(),"SAVE returns original story");require(e.host().availableSaves.contains(3),"Native row2 created slot3");
            require(e.metadata(e.saveDirectory.resolve("slot-3.sav")).icon==4,"Native icon5 saves independent9:20avatar4");
            e.click(400,300,false);tick(e);e.click(400,300,true);menu(e);press(e,"load",trace);menu(e);ImageIO.write(e.render(),"png",out.resolve("load-page.png").toFile());press(e,"@slot:2",trace);menu(e);report.put("load_confirm_actions",actions(e));press(e,actions(e).contains("doload")?"doload":":y",trace);
            for(int i=0;i<10000&&(!e.host().textWaiting||e.session.inSystem());i++){tick(e);if(e.host().textWaiting&&!e.session.inSystem())break;if(e.menuWaiting()&&actions(e).contains("return"))press(e,"return",trace);else if(e.waiting()&&!e.menuWaiting())e.click(400,300,false);}
            require(e.host().textWaiting&&!e.session.inSystem(),"LOAD returns original story");require(script.equals(e.scriptName())&&pc==e.scriptOffset()&&body.equals(e.body()),"Original menu slot3 restores exact script PC and full body");require(e.vm().variables.read(0,6)==context,"Native16 preserves independent saved0:6context rather than avatar9:20");ImageIO.write(e.render(),"png",out.resolve("story-restored.png").toFile());require(e.missingImages.isEmpty(),"No missing native menu or story images");report.put("pass",true);
        }catch(Exception error){report.put("pass",false);report.put("error",error.toString());throw error;}
        finally{report.put("checks",checks);report.put("trace",trace);report.put("media_completion_simulated",true);report.put("original_exe_launched",false);if(e!=null){report.put("last_script",e.scriptName());report.put("last_pc",e.scriptOffset());report.put("last_actions",actions(e));}Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes(StandardCharsets.UTF_8));System.out.println(Json.text(report));}
    }
}
