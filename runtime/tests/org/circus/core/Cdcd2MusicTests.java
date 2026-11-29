package org.circus.core;
import java.io.*;
import java.util.*;

/** Native rectangular hit-test boundaries and portable modal state, no PE assets. */
public final class Cdcd2MusicTests {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static byte[] save(Cdcd2Music m)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();m.save(new DataOutputStream(b));return b.toByteArray();}
    public static int run()throws Exception{
        checks=0;Cdcd2Music m=new Cdcd2Music();
        check(m.hit(172,168)==-1&&m.hit(628,200)==-1,"Native strict bounds exclude row edges");
        for(int n=0;n<10;n++)check(m.hit(400,184+34*n)==n,"Native ten-row hit map");
        check(m.hit(656,189)==10&&m.hit(656,485)==11,"Native scroll arrows");
        check(m.hit(400,544)==12&&m.hit(668,548)==13,"Native play and exit controls");
        check(m.hit(799,599)==-1,"Outside native controls");
        m.active=m.playing=true;m.top=52;m.selected=61;
        for(int n=0;n<Cdcd2Music.COUNT;n++){m.ids[n]=n;m.titles[n]="synthetic "+n;}
        byte[] bytes=save(m);Cdcd2Music cold=new Cdcd2Music();cold.load(new DataInputStream(new ByteArrayInputStream(bytes)));
        check(Arrays.equals(bytes,save(cold))&&cold.top==52&&cold.selected==61,"Final page and selection cold roundtrip");
        for(int invalid:new int[]{-1,53}){m.top=invalid;boolean failed=false;try{cold.load(new DataInputStream(new ByteArrayInputStream(save(m))));}catch(IOException expected){failed=true;}check(failed,"Saved scrollbar extent checked");}
        m.clear();check(!m.active&&!m.playing&&m.top==0&&m.selected==0,"Native transfer clears modal flags");return checks;
    }
    public static void main(String[] args)throws Exception{System.out.println("PASS "+run()+" CDCD2 music checks");}
}
