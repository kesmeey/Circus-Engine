package org.circus.core;

import java.io.*;
import java.util.*;

/** Self-authored sfnt/cmap vectors, independent from supplied font bytes. */
public final class PhChineseTextTests {
    static int checks;
    static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    interface Work{void run()throws Exception;}
    static void fails(Work work,String text)throws Exception{try{work.run();throw new AssertionError("Expected "+text);}catch(IOException e){check(e.getMessage().contains(text),e.toString());}}
    static void w16(byte[] b,int p,int v){b[p]=(byte)(v>>>8);b[p+1]=(byte)v;}
    static void w32(byte[] b,int p,int v){w16(b,p,v>>>16);w16(b,p+2,v);}
    static byte[] fixture(int[] points,int[] gids,boolean indexed){
        int n=points.length,segments=n+1,len=16+segments*8+(indexed?n*2:0),table=40;byte[] b=new byte[table+len];w32(b,0,0x00010000);w16(b,4,1);w32(b,12,0x636d6170);w32(b,20,28);w32(b,24,12+len);w16(b,30,1);w16(b,32,3);w16(b,34,1);w32(b,36,12);
        w16(b,table,4);w16(b,table+2,len);w16(b,table+6,segments*2);int end=table+14,start=end+segments*2+2,delta=start+segments*2,ro=delta+segments*2,array=ro+segments*2;
        for(int i=0;i<n;i++){w16(b,end+2*i,points[i]);w16(b,start+2*i,points[i]);if(indexed){w16(b,delta+2*i,3);w16(b,ro+2*i,array+2*i-(ro+2*i));w16(b,array+2*i,gids[i]==0?0:gids[i]-3);}else w16(b,delta+2*i,gids[i]-points[i]);}
        w16(b,end+2*n,65535);w16(b,start+2*n,65535);w16(b,delta+2*n,1);return b;
    }
    static int ro(int n){return 40+14+(n+1)*6+2;}
    public static int run()throws Exception{
        checks=0;
        int[] points={0x6c89,0x9f63},gids={7,7};byte[] a=fixture(points,gids,false),raw=a.clone();PhChineseText.Result r=PhChineseText.parse(a);
        check(r.entries==2&&r.map.size()==1&&r.map.get(0x9f63)==0x6c89,"Delta branch derives exact non-JIS alias");check(Arrays.equals(a,raw),"Parsing does not mutate input");
        PhChineseText.Result indexed=PhChineseText.parse(fixture(points,gids,true));check(indexed.map.equals(r.map)&&indexed.fingerprint.equals(r.fingerprint),"idRangeOffset+idDelta branch agrees with delta-only vector");
        PhChineseText.Result zero=PhChineseText.parse(fixture(points,new int[]{0,7},true));check(zero.entries==1&&zero.map.isEmpty(),"Zero glyphIdArray entry stays missing even with nonzero delta");
        check(PhChineseText.parse(fixture(new int[]{0x4e00,0x4e01},gids,false)).map.isEmpty(),"Two JIS aliases are skipped as ambiguous");check(PhChineseText.parse(fixture(new int[]{0x6c89,0x6e32},gids,false)).map.isEmpty(),"Two non-JIS aliases are skipped as ambiguous");check(PhChineseText.parse(fixture(new int[]{0x4e00,0x6c89,0x9f63},new int[]{7,7,7},true)).map.isEmpty(),"Three Unicode aliases are skipped without guessing");
        byte[] bounds=fixture(points,gids,true);w16(bounds,ro(2),65534);fails(()->PhChineseText.parse(bounds),"glyphIdArray range");
        byte[] offset=fixture(points,gids,false);w32(offset,20,-16);fails(()->PhChineseText.parse(offset),"Binary range");
        byte[] partial=Arrays.copyOf(a,a.length-1);fails(()->PhChineseText.parse(partial),"Binary range");byte[] wrongPlatform=a.clone();w16(wrongPlatform,32,1);fails(()->PhChineseText.parse(wrongPlatform),"Windows Unicode");byte[] invalidRange=a.clone();w16(invalidRange,40+14+6+2,0x9f64);fails(()->PhChineseText.parse(invalidRange),"Unordered cmap segment");
        check(PhChineseText.authenticated("other-profile",new byte[0],a)==null,"Unknown profile never parses font");check(PhChineseText.authenticated(PhChineseText.PROFILE,new byte[0],a)==null,"Unmatched MES never applies font mapping");
        int count=0;byte[] bits=new byte[8192];for(int cp=0;cp<65536;cp++)if(PhChineseText.strictJis(cp)){count++;bits[cp>>3]|=1<<(cp&7);}check(count==7070,"Full BMP strict repertoire count");check(PhChineseText.sha(bits).equals("81e65282d6149d734be808f820e8b4697b64bf5e3052dbfc5bb9e62bf2072624"),"Entire BMP repertoire equals independent Python shift_jis reference");
        check(!PhChineseText.strictJis(0x00a5)&&!PhChineseText.strictJis(0x203e),"Yen/overline encode aliases are not roundtrip characters");check(PhChineseText.strictJis(0x301c)&&!PhChineseText.strictJis(0xff5e)&&PhChineseText.strictJis(0x2212)&&!PhChineseText.strictJis(0xff0d),"JIS/Windows historical Unicode differences handled explicitly");check(!PhChineseText.strictJis(0x742a)&&PhChineseText.strictJis(0x9af7),"CP932 extension target Qi never becomes JIS source");
        return checks;
    }
}
