package org.circus.core;

import java.io.*;
import java.nio.charset.Charset;
import java.util.*;

/** Localized prose admission must stay distinct from filenames and manual choices. */
public final class CdcdTextTests {
    private static int checks;
    private static void check(boolean condition,String why){checks++;if(!condition)throw new AssertionError(why);}
    private static GameResources resources(final Map<String,byte[]> entries)throws IOException{
        return new GameResources(new GameResources.Storage(){
            public Set<String> paths(){return entries.keySet();}
            public byte[] read(String path,int limit)throws IOException{byte[] b=entries.get(path);if(b==null)throw new FileNotFoundException(path);if(b.length>limit)throw new IOException("limit");return b.clone();}
            public Archive.Source source(String path)throws IOException{final byte[] b=read(path,Integer.MAX_VALUE);return new Archive.Source(){public long size(){return b.length;}public byte[] read(long at,int n)throws IOException{Binary.range(at,n,b.length);return Arrays.copyOfRange(b,(int)at,(int)at+n);}};}
        });
    }
    public static int run()throws Exception{
        checks=0;Profile one=Profiles.get("cdcd-3963"),two=Profiles.get("cdcd2-4d69");
        Map<String,byte[]> entries=new LinkedHashMap<>();entries.put("AdvData/MES/ar_001_a1.mes","different edition".getBytes("UTF-8"));
        GameResources files=resources(entries);
        check(GameText.select(files,one,"auto","@none").charset.equals(Charset.forName("windows-31j")),"Same filename with different bytes cannot activate a localized fingerprint");
        check(GameText.select(files,two,"auto","@none").charset.equals(Charset.forName("windows-31j")),"CDCD2 Japanese prose retains CP932 without trusting a Chinese folder title");
        entries.clear();files=resources(entries);
        check(GameText.select(files,one,"auto","@none").charset.equals(Charset.forName("windows-31j")),"Missing fingerprint source retains original Japanese default");
        String chinese="看惯了的狭窄空间。",japanese="今はもう冬休み。";
        TextCodec manual=GameText.select(files,one,"GBK","@none");
        check(manual.decode(chinese.getBytes("GBK")).equals(chinese),"Manual Chinese choice decodes genuine GBK prose");
        check(GameText.select(files,two,"windows-31j","@none").decode(japanese.getBytes(Binary.SJIS)).equals(japanese),"Explicit Japanese choice decodes native CDCD2 text");
        entries.put("custom.json","{\"character_substitution\":{\"enable\":true,\"source_characters\":\"惯\",\"target_characters\":\"慣\"}}".getBytes("UTF-8"));
        files=resources(entries);
        check(GameText.select(files,one,"GBK","custom.json").decode(chinese.getBytes("GBK")).equals("看慣了的狭窄空间。"),"Explicit mapping is applied after the selected prose decoder");
        check(GameText.select(files,one,"GBK","@none").decode(chinese.getBytes("GBK")).equals(chinese),"Disabled mapping cannot rewrite localized prose");
        check(TextCodec.cp932("abcd\\system\\meswin".getBytes(Binary.SJIS)).equals("abcd\\system\\meswin"),"Prose settings leave byte-exact resource references separate");
        return checks;
    }
}
