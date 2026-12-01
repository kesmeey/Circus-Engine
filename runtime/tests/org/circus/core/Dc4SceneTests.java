package org.circus.core;

import java.io.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

/** Self-authored scene bytes exercise PH lifecycle and state through the real host. */
public final class Dc4SceneTests {
    private static int n;
    private static void check(boolean ok,String why){n++;if(!ok)throw new AssertionError(why);}
    private static byte[] raw(String s){return s.getBytes(Binary.SJIS);}
    private static byte[] black(int width,int height)throws Exception{
        ByteArrayOutputStream packed=new ByteArrayOutputStream();try(DeflaterOutputStream z=new DeflaterOutputStream(packed)){byte[] row=new byte[width*3+1];for(int y=0;y<height;y++)z.write(row);}
        byte[] h=new byte[20];h[0]='C';h[1]='R';h[2]='X';h[3]='G';h[8]=(byte)width;h[9]=(byte)(width>>>8);h[10]=(byte)height;h[11]=(byte)(height>>>8);h[12]=2;h[14]=1;
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(h);out.write(packed.toByteArray());return out.toByteArray();
    }
    private static Dc4Host host()throws Exception{
        Map<String,byte[]> f=new HashMap<>();f.put("AdvData/GRP/NAMES.DAT",new byte[20]);f.put("AdvData/MES/START.MES",new byte[]{0,0,0,0,(byte)0xb6,(byte)0xab,0,0,0,0});byte[] image=black(1920,1080);
        for(String path:new String[]{"OWNED","BG/BLACK","SYSTEM/COMMENTBACK","SYSTEM/COMUCHIP","SYSTEM/COMUSTAMP","SYSTEM/EFFECT"})f.put("AdvData/GRP/"+path+".CRX",image);
        GameResources data=new GameResources(new GameResources.Storage(){public Set<String> paths(){return f.keySet();}public byte[] read(String p,int limit)throws IOException{byte[] b=f.get(p);if(b==null)throw new FileNotFoundException(p);if(b.length>limit)throw new IOException("fixture size limit");return b.clone();}public Archive.Source source(String p)throws IOException{byte[] b=read(p,Integer.MAX_VALUE);return new Archive.Source(){public long size(){return b.length;}public byte[] read(long at,int count)throws IOException{Binary.range(at,count,b.length);return Arrays.copyOfRange(b,(int)at,(int)at+count);}};}});
        Profile profile=Profiles.get("dc4ph-abb6");Dc4Host h=new Dc4Host(new CircusResources(data,profile),TextCodec.identity(),false);h.attach(new Variables(h,profile.variableModel));return h;
    }
    public static int run()throws Exception{
        n=0;Dc4Host h=host();Dc4SceneCommands s=new Dc4SceneCommands();
        s.command(h,"ph.scene.resource",new int[]{1},raw("OWNED"));s.command(h,"ph.scene.center",new int[]{0,0},new byte[0]);s.command(h,"ph.scene.background",new int[0],raw("OWNED"));s.command(h,"ph.scene.fit_background",new int[4],new byte[0]);s.prepare(h);h.scene.publish();
        check(h.scene.slots[1].x==-320&&h.scene.slots[1].y==-180,"PH37 centers the original source rectangle");
        check(h.scene.slots[1].centered,"PH B4 fit survives the shared publish boundary");
        Dc4Geometry.Fit fit=Dc4Geometry.fit(1920,1080);double x=h.scene.slots[1].x+960-960*fit.scaleX-fit.left,y=h.scene.slots[1].y+540-540*fit.scaleY-fit.top;
        check(Math.abs(x)<.0001&&Math.abs(y)<.0001,"Native source-half pivot cancels the37/B4 raw center");
        h.baseCommand("scene.background_move",new int[]{11,22,1,0},new byte[0]);check(h.scene.slots[1].centered&&h.scene.slots[1].x==11&&h.scene.slots[1].y==22,"PH89 changes position without clearing B4 mode");
        s.command(h,"ph.scene.resource",new int[]{1},raw("OWNED"));s.command(h,"ph.scene.background",new int[0],raw("OWNED"));s.prepare(h);h.scene.publish();check(!h.scene.slots[1].centered&&h.scene.slots[1].x==0,"A new ordinary background clears prior native fit");
        s.command(h,"scene.character_transform",new int[]{128,0,0,0},new byte[0]);check(h.scene.slots[4].x==128,"PH actor position remains pixels");
        s.command(h,"scene.character_transform",new int[]{100,640,360,16},new byte[0]);check(h.scene.slots[4].scaleX==100&&h.scene.slots[4].pivotX==640,"PH actor scale and explicit pivot are separate from background fit");
        s.command(h,"scene.character_transform",new int[]{0,0,0,128},new byte[0]);check(h.scene.pending[4].equals("-")&&h.scene.pending[9].equals("-"),"PH negative flag clears actor plus its companion");
        s.command(h,"scene.character_transform",new int[]{0,0,0,255},new byte[0]);check(h.scene.pending[4].equals("-"),"PH255 transform is the native retained state");
        s.command(h,"ph.scene.comments",new int[]{99,2,0,0},new byte[0]);check(s.commentType==2&&h.phSpeech.commentType()==2&&!s.commentsVisible,"Original START initializes a dormant type2 communication controller");
        h.phSpeech.command(h,"ph.comment.text",new int[0],raw("owned caption"));check(h.phSpeech.commentCount()==1,"Type2 initialization admits native caption queue data");
        s.command(h,"ph.scene.comments",new int[]{7,0,0,0},new byte[0]);check(s.commentsVisible,"PH AB7 enables queued communication display");
        s.command(h,"ph.scene.comments",new int[]{0,0,0,0},new byte[0]);check(!s.commentsVisible&&h.phSpeech.commentCount()==1,"PH AB0 hides the type2 panel while retaining its queue");
        s.command(h,"ph.scene.comments",new int[]{1,0,0,0},new byte[0]);check(s.commentsVisible&&h.phSpeech.commentCount()==1,"PH AB1 type2 view reset retains source messages");
        ByteArrayOutputStream saved=new ByteArrayOutputStream();s.save(new DataOutputStream(saved));Dc4SceneCommands restored=new Dc4SceneCommands();restored.load(new DataInputStream(new ByteArrayInputStream(saved.toByteArray())));check(restored.commentsVisible&&restored.commentType==2,"PH scene snapshot retains independent communication state");
        s.command(h,"ph.scene.comments",new int[]{-1,0,0,0},new byte[0]);check(!s.commentsVisible&&h.phSpeech.commentCount()==0,"PH AB-1 clears the native communication queue");
        try{s.command(h,"ph.scene.gamma",new int[]{30,0,0,0},new byte[0]);throw new AssertionError("Unreviewed gamma silently succeeded");}catch(IOException expected){n++;}
        h.scene.slots[1].x=91;h.scene.slots[1].y=32;s.command(h,"ph.scene.background",new int[0],raw(":n"));
        check(s.cameraLatch&&!h.scene.novelMode,"PH49:n retains the native camera latch without selecting an empty novel message template");
        s.command(h,"ph.scene.resource",new int[]{1},raw("OWNED"));check(h.scene.slots[1].x==91&&h.scene.slots[1].y==32&&!h.scene.novelMode,"PH:n preserves the background object only during image binding");
        ByteArrayOutputStream latchBytes=new ByteArrayOutputStream();s.save(new DataOutputStream(latchBytes));Dc4SceneCommands latchCopy=new Dc4SceneCommands();latchCopy.load(new DataInputStream(new ByteArrayInputStream(latchBytes.toByteArray())));check(latchCopy.cameraLatch,"PH scene snapshots preserve the native camera latch separately from message mode");
        s.command(h,"ph.scene.background",new int[0],raw(":r"));s.command(h,"ph.scene.resource",new int[]{1},raw("OWNED"));check(!s.cameraLatch&&!h.scene.novelMode&&h.scene.slots[1].x==0,"PH49:r restores normal background-object reset while retaining regular dialogue");
        h.phScene.command(h,"ph.scene.background",new int[0],raw(":n"));h.scene.slots[1].x=-320;h.scene.slots[1].y=-180;h.scene.slots[1].centered=true;
        h.scene.camera.start(0,150,300,-200);h.scene.camera.start(1,175,100,50);h.scene.camera.elapse(123);
        float storyZoom=h.scene.camera.zoom,storyX=h.scene.camera.x,storyY=h.scene.camera.y;long storyTime=h.scene.camera.elapsed;
        h.enterSystem();
        check(h.scene.camera.isPh()&&h.scene.camera.zoom==100&&h.scene.camera.x==0&&h.scene.camera.y==0&&!h.scene.camera.active(),"PH system screens use an identity camera even during a story camera animation");
        check(h.systemScene.camera.zoom==storyZoom&&h.systemScene.camera.x==storyX&&h.systemScene.camera.y==storyY&&h.systemScene.camera.elapsed==storyTime&&h.systemScene.camera.active(),"System entry captures the original story camera before resetting its independent viewport");
        h.scene.camera.elapse(500);check(h.systemScene.camera.elapsed==storyTime,"Menu animation cannot advance the captured story camera");
        check(!h.phScene.cameraLatch&&h.systemScene.layers[1].x==-320&&h.systemScene.layers[1].y==-180&&h.systemScene.layers[1].centered,"System entry clears the live retention latch and preserves the captured story background transform");
        h.command("ph.scene.resource",new int[]{1},raw("OWNED"));h.command("ph.scene.background",new int[0],raw("OWNED"));h.phScene.prepare(h);h.scene.publish();
        check(h.scene.slots[1].x==0&&h.scene.slots[1].y==0&&!h.scene.slots[1].centered,"A system background replaces the centered story object at its own origin");
        restoreCast(h);
        fastForward(h);
        castOpacity();
        inlineActorTone();
        screenEffect();
        restoreDialogueScene();
        speakerFaces();
        return n;
    }

    private static void castOpacity()throws Exception{
        Dc4Host h=host();
        Dc3Scene.Layer actor=h.scene.slots[4];
        actor.resource="OWNED";
        h.command("scene.character_transform",new int[]{0,1,0,128},new byte[0]);
        h.elapse(50);
        check(actor.alpha>0&&actor.alpha<255,"Authored PH actor fade still interpolates");
        h.command("ph.scene.stop",new int[2],new byte[0]);
        check(actor.alpha==0&&h.scene.moves.isEmpty(),"PH stop drains the queued fade to its authored endpoint");

        h.command("ph.scene.resource",new int[]{4},raw("OWNED"));
        h.command("ph.scene.character",new int[]{0},raw("."));
        h.command("ph.scene.character_move",new int[]{0,-10,64,1},new byte[0]);
        h.command("wait.duration",new int[]{0,0},new byte[0]);
        check(actor.alpha==255&&h.scene.published.layers[4].alpha==255,"A new actor pose does not carry the previous actor's opacity");
        h.elapse(50);
        check(actor.alpha==255&&actor.y<0,"Position-only motion keeps the new pose opaque");

        h.command("ph.scene.resource",new int[]{4},raw("OWNED"));
        h.command("scene.character_transform",new int[]{3,2,0,64},new byte[0]);
        h.command("wait.duration",new int[]{0,0},new byte[0]);
        h.elapse(160);
        check(actor.alpha>0&&actor.alpha<255,"Preparing the next pose preserves a live entrance animation");
        h.command("scene.camera",new int[]{0,130,0,-100},new byte[0]);
        check(actor.alpha==255&&h.scene.moves.isEmpty(),"Changing the PH camera completes the actor's entrance");
    }

    private static void inlineActorTone()throws Exception{
        Dc4Host h=host();
        Dc3Scene.Layer[] layers=h.scene.slots;
        layers[1].resource="BG/DAY";
        layers[4].resource="BST/POSE*,BST/CAST";
        layers[4].alpha=215;
        layers[4].x=59;
        layers[5].resource="BST/POSE_B@,BST/CAST";
        layers[6].resource="BST/POSE,BST/CAST";
        layers[19].resource="BST/NEXT_B*,BST/CAST";
        layers[20].resource="BST/NEXT_B*,BST/CAST";
        layers[21].resource="BST/NEXT_B@,BST/CAST";
        layers[22].resource="BG/DUSK";
        h.command("text.body",new int[0],raw("@b1@t2@w1@b2@t2@w2@b3@t2@w3@t2@wb4Owned line"));
        h.beforeInstruction(Profiles.get("dc4ph-abb6"),6);
        h.command("wait.message",new int[]{0,0},new byte[0]);
        h.elapse(199);
        check(layers[4].resource.equals("BST/POSE*,BST/CAST")&&layers[1].resource.equals("BG/DAY"),"PH timed swaps wait for the original dialogue clock");
        h.elapse(1);
        check(layers[4].resource.equals("BST/NEXT*,BST/CAST"),"PH clears the close-up suffix while preserving the current dusk filter");
        check(layers[5].resource.equals("BST/NEXT_B@,BST/CAST"),"PH inherits the current close-up and night filter over the chip preparation filter");
        check(layers[6].resource.equals("BST/NEXT,BST/CAST"),"PH daytime actor stays neutral when its replacement was prepared with a filter");
        check(layers[4].alpha==215&&layers[4].x==59,"PH expression swaps preserve actor opacity and position");
        check(layers[19].resource.isEmpty()&&layers[1].resource.equals("BG/DUSK"),"PH consumes the actor chip and separately applies the authored background change");
    }

    private static void screenEffect()throws Exception{
        Dc4Host h=host();
        h.command("ph.scene.resource",new int[]{22},raw("SYSTEM/EFFECT"));
        h.command("ph.scene.effect",new int[]{1,2},new byte[0]);
        h.command("wait.duration",new int[]{254,0},new byte[0]);
        check(h.remainingMillis()==400&&h.scene.quads.size()==1,"PH wait-motion tracks the prepared screen effect");
        Dc3Scene.Quad effect=h.scene.quads.get(0);
        check(effect.width==732&&h.scene.capture().quads.isEmpty()&&h.scene.published.quads.isEmpty(),"Live atlas rectangle stays out of retained scene frames");

        // Simulate a previous build that saved the active overlay in both frames.
        h.scene.published.quads.add(effect.copy());
        h.scene.fade.from.quads.add(effect.copy());
        ByteArrayOutputStream saved=new ByteArrayOutputStream();
        h.save(new DataOutputStream(saved));
        Dc4Host restored=host();
        restored.load(new DataInputStream(new ByteArrayInputStream(saved.toByteArray())));
        check(restored.scene.quads.size()==1&&restored.scene.capture().quads.isEmpty(),"Restoring a live effect keeps its lifetime and presentation ownership");
        check(restored.scene.published.quads.isEmpty()&&restored.scene.fade.from.quads.isEmpty(),"Old save cannot reintroduce the overlay through a retained frame");
        restored.elapse(399);
        check(restored.waiting()&&restored.scene.quads.size()==1,"Ordinary play retains the effect until the end of its clock");
        restored.elapse(1);
        check(!restored.waiting()&&restored.scene.quads.isEmpty(),"Finishing the clock releases the wait and clears the overlay");

        h.fastForward(true);
        h.elapse(16);
        check(!h.waiting()&&h.phScene.animationRemaining()==0&&h.scene.quads.isEmpty()&&h.scene.published.quads.isEmpty(),"Skipping a PH screen effect clears it before the following scene publishes");
    }

    private static void restoreDialogueScene()throws Exception{
        Dc4Host h=host();
        for(int slot=4;slot<8;slot++){
            h.scene.slots[slot].resource="OWNED";
            h.scene.slots[slot].alpha=0;
        }
        h.scene.slots[4].resource="BST/EXPRESSION,BST/ACTOR";
        h.scene.move(6,0,0,255,400);
        h.elapse(100);
        int entranceAlpha=h.scene.slots[6].alpha;
        h.command("ph.scene.resource",new int[]{22},raw("SYSTEM/EFFECT"));
        h.command("ph.scene.effect",new int[]{1,2},new byte[0]);
        h.command("text.body",new int[0],raw("owned line"));
        h.beforeInstruction(Profiles.get("dc4ph-abb6"),6);
        h.command("wait.message",new int[]{0,0},new byte[0]);
        check(h.dialogue.waiting()&&h.scene.quads.size()==1,"Legacy fixture saves a transition over settled dialogue");

        ByteArrayOutputStream scriptBytes=new ByteArrayOutputStream();
        scriptBytes.write(new byte[]{0,0,0,0,(byte)0xb6,(byte)0xab});
        writeActorBinding(scriptBytes,3);
        scriptBytes.write(new byte[]{0x4b,'a',0}); // Other paths can enter here.
        writeActorBinding(scriptBytes,0,"BST/POSE,BST/ACTOR");
        writeActorBinding(scriptBytes,1);
        scriptBytes.write(new byte[]{(byte)0x8b,0,0,5,0,0,0,(byte)0x81,0});
        writeActorBinding(scriptBytes,2);
        scriptBytes.write(new byte[]{6,0,0});
        int next=scriptBytes.size();
        scriptBytes.write(new byte[]{0,0,0});
        MesScript script=new MesScript("OWNED",scriptBytes.toByteArray(),Profiles.get("dc4ph-abb6"));

        ByteArrayOutputStream saved=new ByteArrayOutputStream();
        h.save(new DataOutputStream(saved));
        Dc4Host loaded=host();
        loaded.load(new DataInputStream(new ByteArrayInputStream(saved.toByteArray())));
        loaded.restored(script,next);
        check(loaded.scene.slots[4].alpha==255&&loaded.scene.published.layers[4].alpha==255,"Reload repairs alpha for a shown actor with an inline expression change");
        check(loaded.scene.slots[5].alpha==0,"Reload preserves the explicit fade-out after the actor was bound");
        check(loaded.scene.slots[6].alpha==entranceAlpha&&loaded.scene.moves.size()==1,"Reload preserves an in-progress actor fade");
        check(loaded.scene.slots[7].alpha==0,"A bind on the other side of a jump target cannot establish visibility");
        check(loaded.scene.quads.isEmpty()&&loaded.phScene.animationRemaining()==0,"Reloading settled dialogue clears the old transition immediately");
    }

    private static void writeActorBinding(ByteArrayOutputStream script,int actor)throws IOException{
        writeActorBinding(script,actor,"OWNED");
    }
    private static void writeActorBinding(ByteArrayOutputStream script,int actor,String resource)throws IOException{
        script.write(new byte[]{0x3c,(byte)(actor+4)});
        script.write(raw(resource));
        script.write(new byte[]{0,0x3f,(byte)actor,'.',0});
    }

    private static void speakerFaces()throws Exception{
        Dc4Host h=host();
        int face=h.scene.layout.face;
        h.scene.slots[face].resource="FACE/OLD";
        h.scene.slots[face+1].resource="FACE/OLD-OVERLAY";
        h.command("ph.scene.background",new int[0],raw(":n"));
        h.command("ph.scene.background",new int[0],raw(":r"));
        check(!h.scene.slots[face].resource.isEmpty()&&!h.scene.slots[face+1].resource.isEmpty(),"PH retention markers leave the speaker face slots intact");
        h.command("ph.scene.resource",new int[]{face},raw("FACE/PREVIOUS"));
        h.command("ph.scene.resource",new int[]{1},raw("OWNED"));
        h.command("ph.scene.resource",new int[]{face+1},raw("FACE/NEW"));
        h.command("ph.scene.background",new int[0],raw("OWNED"));
        check(h.scene.slots[face].resource.isEmpty()&&h.scene.slots[face+1].resource.isEmpty(),"A named PH background releases both live speaker faces");
        h.command("wait.duration",new int[]{0,0},new byte[0]);
        check(h.scene.slots[face].resource.isEmpty()&&h.scene.slots[face+1].resource.equals("FACE/NEW"),"A face prepared after the background preload replaces earlier face requests");

        h.scene.slots[face].resource="FACE/OLD";
        h.command("text.body",new int[0],raw("Owned line after changing the background"));
        h.beforeInstruction(Profiles.get("dc4ph-abb6"),6);
        h.command("wait.message",new int[]{0,0},new byte[0]);
        ByteArrayOutputStream saved=new ByteArrayOutputStream();h.save(new DataOutputStream(saved));
        ByteArrayOutputStream script=new ByteArrayOutputStream();
        script.write(new byte[]{0,0,0,0,(byte)0xb6,(byte)0xab,0,0x3c,1});
        script.write(raw("OWNED\0"));
        script.write(new byte[]{0x3c,(byte)(face+1)});
        script.write(raw("FACE/NEW\0"));
        script.write(0x49);script.write(raw("OWNED\0"));
        script.write(0x49);script.write(raw(":n\0"));
        script.write(new byte[]{(byte)0xb0,0,0,0,0,0,0,0,0});
        script.write(new byte[]{(byte)0x8e,0,0,0,0,0,0,0,0});
        script.write(new byte[]{(byte)0xb0,0,0,0,0,0,0,0,0});
        script.write(new byte[]{6,0,0});
        int next=script.size();script.write(new byte[]{0,0,0});
        Dc4Host loaded=host();loaded.load(new DataInputStream(new ByteArrayInputStream(saved.toByteArray())));
        loaded.restored(new MesScript("OWNED",script.toByteArray(),Profiles.get("dc4ph-abb6")),next);
        check(loaded.scene.slots[face].resource.isEmpty()&&loaded.scene.published.layers[face].resource.isEmpty(),"Restoring legacy dialogue removes a face left behind by a proven background change");
        check(loaded.scene.slots[face+1].resource.equals("FACE/NEW"),"Restoring the same legacy scene keeps its own prepared face");

        loaded.scene.slots[face].resource="FACE/CURRENT";
        loaded.signal(loaded.waitTicket(),MesVm.HostSignal.ADVANCE);
        check(loaded.dialogue.waiting()&&loaded.scene.slots[face].resource.equals("FACE/CURRENT"),"A tap that only completes text keeps the current portrait");
        loaded.scene.pending[face]="FACE/NEXT";
        loaded.signal(loaded.waitTicket(),MesVm.HostSignal.ADVANCE);
        check(!loaded.dialogue.waiting()&&loaded.scene.slots[face].resource.isEmpty(),"Leaving an ordinary PH message releases its primary face");
        check(loaded.scene.slots[face+1].resource.equals("FACE/NEW")&&loaded.scene.pending[face].equals("FACE/NEXT"),"Message advance leaves the secondary face and next prepare intact");

        loaded.command("text.body",new int[0],raw("Automatic text"));
        loaded.beforeInstruction(Profiles.get("dc4ph-abb6"),0x15);
        check(loaded.dialogue.waitReason()==8,"Implicit text rendering uses the separate display wait");
        loaded.signal(loaded.waitTicket(),MesVm.HostSignal.TEXT_COMPLETE);
        check(!loaded.dialogue.waiting()&&loaded.scene.slots[face].resource.equals("FACE/NEXT"),"The implicit display wait retains its primary face");

        loaded.command("text.body",new int[0],raw("Current message"));
        loaded.beforeInstruction(Profiles.get("dc4ph-abb6"),6);
        loaded.command("wait.message",new int[]{0,0},new byte[0]);
        MesScript sameScene=new MesScript("SAME",new byte[]{0,0,0,0,(byte)0xb6,(byte)0xab,0,6,0,0,6,0,0,0,0,0},Profiles.get("dc4ph-abb6"));
        loaded.history.clear();
        loaded.history.append("","Previous message","",sameScene.name,8);
        loaded.history.append("",loaded.dialogue.shownText,"",sameScene.name,10);
        Dc4SceneCommands.restoreDialoguePortraits(loaded,sameScene,13);
        check(!loaded.scene.slots[face].resource.isEmpty(),"A history offset without a physical message wait cannot prove the older face is stale");
        loaded.history.entries.get(0).pc=7;
        Dc4SceneCommands.restoreDialoguePortraits(loaded,sameScene,13);
        check(loaded.scene.slots[face].resource.isEmpty()&&!loaded.scene.slots[face+1].resource.isEmpty(),"An exact prior wait in the saved history repairs the primary face even on the same background");
    }

    private static void restoreCast(Dc4Host h)throws Exception{
        Dc3Scene.Layer body=h.scene.slots[4],overlay=h.scene.slots[9];
        body.resource="BST/POSE,BST/SET";
        body.x=126;body.y=-20;body.scaleX=body.scaleY=78;body.priority=40;body.alpha=210;
        overlay.resource="BST/EXPRESSION,BST/SET";
        h.enterSystem();
        h.scene.slots[4]=new Dc3Scene.Layer();
        h.scene.slots[9].resource="BST/OTHER";
        h.command("ph.scene.resource",new int[]{4},raw("--"));
        h.command("ph.scene.character",new int[]{0},raw("--"));
        h.command("ph.scene.character_overlay",new int[]{0},raw("--"));
        h.scene.publish();
        Dc3Scene.Layer restored=h.scene.slots[4];
        check(restored!=body&&restored.resource.equals(body.resource)&&restored.x==126&&restored.y==-20&&restored.scaleX==78&&restored.priority==40&&restored.alpha==210,"PH menu restores the captured actor pose, position and compositing state");
        check(h.scene.slots[9].resource.equals("BST/EXPRESSION,BST/SET"),"PH menu restores the actor's matching companion");
        h.scene.slots[10].resource="BST/OTHER";
        h.command("ph.scene.character_overlay",new int[]{1},raw("--"));
        check(h.scene.slots[10].resource.isEmpty(),"An empty captured companion clears the previous menu texture");
    }

    private static void fastForward(Dc4Host h)throws Exception{
        h.scene.camera.speed=250;
        h.command("scene.camera",new int[]{1,145,-250,300},new byte[0]);
        h.command("wait.duration",new int[]{254,0},new byte[0]);
        h.elapse(16);
        check(h.waiting()&&h.remainingMillis()==49984&&h.scene.camera.active(),"Ordinary play still waits for the camera animation");
        h.fastForward(true);
        h.elapse(16);
        check(!h.waiting()&&!h.scene.camera.active()&&h.scene.camera.zoom==145&&h.scene.camera.x==-250,"Fast forward completes an already active motion wait at its exact endpoint");
        check(h.scene.published.camera.zoom==145,"The next transition uses the completed camera view");
        h.skipAllowed=false;
        h.command("wait.duration",new int[]{0,1},new byte[0]);
        h.elapse(16);
        check(h.waiting()&&h.remainingMillis()==-1,"A scripted skip lock still requires the player's input");
        h.skipAllowed=true;
        h.elapse(16);
        check(!h.waiting(),"Fast forward clears the interruptible non-text pause");
        h.command("audio.voice",new int[0],raw("VOICE/OWNED"));
        h.command("wait.duration",new int[]{1,0},new byte[0]);
        check(!h.audioIsActive(5)&&h.audioResource(5).equals("VOICE/OWNED"),"Fast forward records the voice reference without starting playback");
        h.elapse(16);
        h.command("media.movie",new int[0],raw("OWNED"));
        h.elapse(16);
        check(h.waiting()&&!h.movie.isEmpty(),"Fast forward leaves an active movie to its media owner");
    }
}
