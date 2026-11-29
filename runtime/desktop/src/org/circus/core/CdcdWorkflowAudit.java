package org.circus.core;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Private installed-data workflow probe. It drives actual original pointer
 * controls and never writes the original game or runs its executable. */
public final class CdcdWorkflowAudit {
    private static int checks;
    private static void check(boolean value,String why)throws IOException{checks++;if(!value)throw new IOException(why);}
    private static String where(DesktopEngine e){return e.scriptName()+"@"+Integer.toHexString(e.scriptOffset());}
    private static List<String> actions(DesktopEngine e){List<String> a=new ArrayList<>();for(DesktopEngine.Control c:e.controls())if(!c.action.isEmpty()&&!a.contains(c.action))a.add(c.action);return a;}
    private static void press(DesktopEngine e,String action,List<Object> events)throws Exception{for(DesktopEngine.Control c:e.controls())if(c.action.equals(action)){int x=(c.left+c.right)/2,y=(c.top+c.bottom)/2;events.add(Json.obj("where",where(e),"action",action,"pointer",new int[]{x,y}));e.pointerDown(x,y);e.pointerUp(x,y);return;}throw new IOException("Missing original action "+action+" at "+where(e)+" "+actions(e));}
    private static void shot(DesktopEngine e,Path out,String name)throws Exception{BufferedImage image=e.render();try{ImageIO.write(image,"png",out.resolve(name+".png").toFile());}finally{image.flush();}}
    private static void media(DesktopEngine e)throws Exception{for(int ch=0;ch<6;ch++)e.audioCompleted(ch,e.audioGeneration(ch));e.mediaCompleted(e.ticket());}
    private static void settle(DesktopLegacy e)throws Exception{for(int n=0;n<20000;n++){e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());if(e.menuWaiting()||e.host().textWaiting&&!e.body().isEmpty())return;media(e);e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);if(e.host().remainingMillis()<0)e.click(400,300,false);}throw new IOException("Settle budget at "+where(e));}
    private static void choose(DesktopLegacy e,String action,List<Object> events)throws Exception{press(e,action,events);settle(e);}
    private static void saveLoad(DesktopLegacy e,Path out,List<Object> events)throws Exception{
        String script=e.scriptName(),body=e.body();int pc=e.scriptOffset();byte[] before=e.snapshot();e.save(out.resolve("portable.sav"));e.restore(out.resolve("portable.sav"));check(Arrays.equals(before,e.snapshot()),"File portable snapshot roundtrip byte equality");
        press(e,":c",events);check(e.controls().isEmpty(),"Original :c hides message and toolbar");e.click(400,300,false);check(e.scriptName().equals(script)&&e.scriptOffset()==pc&&e.body().equals(body),"Unhiding original message does not advance prose");
        press(e,":m",events);settle(e);shot(e,out,"save-advmenu");choose(e,actions(e).contains("save")?"save":"s",events);shot(e,out,"save-page");CdcdHost h=(CdcdHost)e.host();check(h.gridWaiting&&h.saveGrid,"Original SAVE invokes own service6");check(h.gridSlot(0)==1&&h.gridSlot(1)==0&&h.gridSlot(2)==2,"Native first page quick slots reversed");choose(e,"@slot:2",events);shot(e,out,"save-confirm");
        for(int n=0;n<8&&!Files.isRegularFile(e.saveDirectory.resolve("slot-2.sav"));n++){List<String> a=actions(e);String pick=a.contains("yes")?"yes":a.contains("dosave")?"dosave":a.contains("iconset00")?"iconset00":a.stream().filter(x->x.endsWith("_icon")).findFirst().orElse(null);if(pick==null)throw new IOException("Save confirmation "+where(e)+a);choose(e,pick,events);}
        check(Files.isRegularFile(e.saveDirectory.resolve("slot-2.sav")),"Original SAVE writes runtime-owned slot2");
        for(int n=0;n<4&&e.menuWaiting();n++){if(actions(e).contains("return"))choose(e,"return",events);else{events.add(Json.obj("where",where(e),"action","right-click return","pointer",new int[]{400,300}));e.click(400,300,true);settle(e);}}
        check(e.scriptName().equals(script)&&e.scriptOffset()==pc&&e.body().equals(body),"Save returns to exact caller sentence");
        e.vm().signalHost(e.ticket(),MesVm.HostSignal.ADVANCE);settle(e);check(e.scriptOffset()!=pc,"Caller advances after Save");e.action(":menu");settle(e);choose(e,"load",events);shot(e,out,"load-page");check(e.host().gridWaiting&&!e.host().saveGrid,"Original LOAD invokes own service6");choose(e,"@slot:2",events);shot(e,out,"load-confirm");
        for(int n=0;n<8&&!e.scriptName().equals(script);n++){List<String>a=actions(e);String pick=a.contains("yes")?"yes":a.contains("doload")?"doload":null;if(pick==null)throw new IOException("Load confirmation "+where(e)+a);choose(e,pick,events);}
        check(e.scriptName().equals(script)&&e.scriptOffset()==pc&&e.body().equals(body),"Original LOAD restores exact saved sentence");shot(e,out,"load-restored");
    }
    public static void main(String[] args)throws Exception{
        if(args.length<3)throw new IllegalArgumentException("CdcdWorkflowAudit GAME NEW_OUTPUT BRANCH [--full|--save-load]");
        Path game=Paths.get(args[0]).toRealPath(),out=Paths.get(args[1]).toAbsolutePath().normalize();if(Files.exists(out)||out.startsWith(game))throw new IOException("Use new output outside game");Files.createDirectories(out);String branch=args[2];boolean full=Arrays.asList(args).contains("--full"),saved=Arrays.asList(args).contains("--save-load");
        System.setProperty("dc.saveRoot",out.resolve("saves").toString());System.setProperty("dc.cacheRoot",out.resolve("cache").toString());
        Map<String,Object> report=new LinkedHashMap<>();List<Object> events=new ArrayList<>();Set<String> scripts=new LinkedHashSet<>();int lines=0;String last="";boolean selected=false,done=false;int creditsPage=-1;
        try(DesktopRuntime runtime=new DesktopRuntime(game,false,"CDCD.EXE")){
            DesktopLegacy e=(DesktopLegacy)runtime.engine;check(e.host() instanceof CdcdHost,"Own CDCD factory");
            try{settle(e);choose(e,"03",events);choose(e,"start",events);
                for(int step=0;step<200000;step++){
                    e.tick(1000);if(e.vm().status()==MesVm.Status.FAULT)throw new IOException(e.vm().error());
                    if(scripts.add(e.scriptName())){shot(e,out,"script-"+scripts.size());System.out.println("SCRIPT "+e.scriptName()+" lines="+lines);}
                    CdcdCredits credits=((CdcdHost)e.host()).cdcdCredits;if(credits.active&&credits.page!=creditsPage){creditsPage=credits.page;shot(e,out,"credits-"+credits.variant+"-"+credits.page);}
                    if(e.menuWaiting()){
                        if(e.scriptName().equalsIgnoreCase("heroine_sel")){if(selected){done=true;shot(e,out,"returned-selector");break;}press(e,branch,events);selected=true;continue;}
                        List<String> a=actions(e);if(selected&&a.contains("start")){done=true;shot(e,out,"returned-title");break;}
                        String action=a.contains("yes")?"yes":a.isEmpty()?null:a.get(0);if(action==null)throw new IOException("Unresolved menu "+where(e)+a);press(e,action,events);continue;
                    }
                    if(e.host().textWaiting&&!e.body().isEmpty()&&!last.equals(where(e))){last=where(e);lines++;check(!e.body().contains("\ufffd"),"Original prose decodes without replacement");
                        if(selected&&lines==40){shot(e,out,"story40");byte[] raw=e.snapshot();DesktopLegacy cold=new DesktopLegacy(e.resources,e.codec,false);cold.restore(raw);check(where(e).equals(where(cold))&&e.body().equals(cold.body()),"Cold snapshot restores exact story position/body");if(saved){saveLoad(e,out,events);report.put("native_save_load",true);}if(!full){done=true;break;}}
                    }
                    media(e);e.vm().signalHost(e.ticket(),MesVm.HostSignal.TEXT_COMPLETE);if(e.waiting()&&(e.host().textWaiting||e.host().remainingMillis()<0))e.click(400,300,false);if(e.halted())throw new IOException("Unexpected halt "+where(e));
                }
                check(done,"Natural branch workflow reaches target or returns selector/title");check(e.missingImages.isEmpty(),"Rendered original screens have no missing images");report.put("pass",true);
            }catch(Exception failure){report.put("pass",false);report.put("error",failure.toString());throw failure;}
            finally{report.put("checks",checks);report.put("branch",branch);report.put("full_route",full);report.put("lines",lines);report.put("scripts",scripts);report.put("events",events);report.put("last",where(e));report.put("actions",actions(e));report.put("missing_images",e.missingImages);report.put("failed_optional_sound",((CdcdHost)e.host()).failedSoundRequest);report.put("original_exe_executed",false);report.put("original_directory_written",false);report.put("media_completion_simulated",true);Files.write(out.resolve("report.json"),(Json.text(report)+"\n").getBytes(StandardCharsets.UTF_8));}
        }
        System.out.println(Json.text(report));
    }
}
