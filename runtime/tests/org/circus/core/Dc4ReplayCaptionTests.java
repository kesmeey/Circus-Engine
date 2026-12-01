package org.circus.core;

import java.io.*;
import java.util.*;

/** Scenario captions keep their original button owner, interaction state and text. */
public final class Dc4ReplayCaptionTests {
    private static int checks;

    private static void check(boolean condition,String message){
        checks++;if(!condition)throw new AssertionError(message);
    }
    private static byte[] sjis(String text){return text.getBytes(Binary.SJIS);}
    private static List<String> visible(Dc3Ui.Panel panel,int hovered,int pressed){
        List<String> result=new ArrayList<>();
        for(Dc3Ui.Text text:panel.texts)if(text.visible(hovered,pressed))result.add(text.text);
        return result;
    }
    private static void button(MesVm.Host host,String action,int left,String caption)throws IOException{
        host.command("host.command_with_string",new int[]{left,132,left+200,266},sjis(action));
        for(int state=1;state<=2;state++)host.command("ui.button_text",new int[]{520,46,135,state},sjis(caption));
    }
    private static void words(ByteArrayOutputStream out,int opcode,int... args){
        out.write(opcode);for(int arg:args){out.write(arg);out.write(arg>>>8);}
    }
    private static void payload(ByteArrayOutputStream out,int opcode,String text)throws IOException{
        out.write(opcode);out.write(sjis(text));out.write(0);
    }
    private static MesScript originalScenario(String first,String second)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(new byte[]{0,0,0,0,(byte)0xb6,(byte)0xab,0});
        for(int n=0;n<2;n++){
            words(out,0x72,328+200*n,132,528+200*n,266);
            payload(out,0x54,"sce"+n);
            for(int state=1;state<=2;state++){
                words(out,0x76,520,46,135,state);payload(out,0x5d,n==0?first:second);
            }
        }
        out.write(new byte[]{0,0,0});
        return new MesScript("SCE_TEST",out.toByteArray(),Profiles.get("dc4ph-abb6"));
    }
    public static int run()throws Exception{
        checks=0;
        Dc4Host host=new Dc4Host(null,new TextCodec("題","文"),true);
        String first="@s◆第一題◆",second="@s◆第二題◆";
        button(host,"sce0",328,first);button(host,"sce1",528,second);
        Dc3Ui.Panel panel=host.ui.current;
        check(visible(panel,-1,-1).isEmpty(),"Idle scenario menu has no hover caption");
        check(visible(panel,0,-1).equals(Collections.singletonList(first)),"Only the first hover caption appears, as authored CP932");
        check(visible(panel,1,1).equals(Collections.singletonList(second)),"Press draws only the matching second caption");
        check(visible(Dc3Ui.copy(panel),1,-1).equals(Collections.singletonList(second)),"Panel round trip preserves the caption owner");
        host.ui.hovered=0;
        Dc3Ui.Panel frozen=SceneCaptures.ddPanel(host.ui,null);
        check(visible(frozen,-1,-1).equals(Collections.singletonList(first)),"Frozen scene keeps only the visible caption");

        // Reproduce the old wire with no association and text already remapped.
        for(Dc3Ui.Text text:panel.texts){text.buttonIndex=-1;text.text=host.dialogue.codec.apply(text.text);}
        Dc3Ui.Panel legacy=Dc3Ui.copy(panel);
        check(visible(legacy,-1,-1).size()==4,"Legacy panel parses with its original text records");
        host.phUi.restoreSceneCaptions(legacy,originalScenario(first,second));
        check(visible(legacy,-1,-1).isEmpty()&&visible(legacy,0,-1).equals(Collections.singletonList(first)),
                "Legacy Scenario Mode restore rebinds raw captions from the original script");
        return checks;
    }
    public static void main(String[] args)throws Exception{System.out.println("Dc4ReplayCaptionTests "+run()+" PASS");}
}
