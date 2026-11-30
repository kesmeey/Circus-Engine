package org.circus.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Self-authored packaged-resource/index contracts; no supplied game bytes. */
public final class BundledStorageTests {
    private static int checks;
    private static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    private interface Work{void run()throws Exception;}
    private static void reject(Work work)throws Exception{try{work.run();throw new AssertionError("Invalid bundled metadata accepted");}catch(IOException expected){checks++;}}
    private static byte[] utf8(String text){return text.getBytes(StandardCharsets.UTF_8);}
    private static String item(String path,String asset,String length,String extra){return "{\"path\":\""+path+"\",\"asset\":\""+asset+"\",\"length\":"+length+",\"sha256\":\""+Binary.sha256(new byte[]{1,2,3})+"\""+extra+"}";}
    private static byte[] index(String files){return utf8("{\"schema\":1,\"files\":["+files+"]}");}
    private static String image(String fields){return ",\"image\":{\"x\":-3,\"y\":7,\"width\":3,\"height\":2,\"bpp\":24,\"encoding\":\"jpeg\""+fields+"}";}
    public static int run()throws Exception{
        checks=0;String valid=item("Advdata/BG/test.CRX","game/test.jpg","3",image(""));BundledResourceIndex entries=new BundledResourceIndex(index(valid));
        check(entries.paths().equals(Collections.singleton("Advdata/BG/test.CRX")),"Bundled paths preserve original spelling");
        BundledResourceIndex.Entry entry=entries.entry("ADVDATA/bg/test.crx");check(entry.length==3&&entry.asset.equals("game/test.jpg")&&entry.image.x==-3&&entry.image.y==7&&entry.image.width==3&&entry.image.height==2&&entry.image.bpp==24,"Packaged bytes and original geometry have distinct explicit metadata");
        reject(()->new BundledResourceIndex(index(item("a","b","1.5",""))));reject(()->new BundledResourceIndex(index(item("a","b","-1",""))));reject(()->new BundledResourceIndex(index(item("a","b","4294967296",""))));
        BundledResourceIndex wide=new BundledResourceIndex(index(item("archive.pck","game/a.bin","4294967295","")));check(wide.entry("archive.pck").length==0xffffffffL,"Index retains unsigned ZIP32 lengths above signed int");
        reject(()->new BundledResourceIndex(index(item("../a","game/a","3",""))));reject(()->new BundledResourceIndex(index(item("a","../game/a","3",""))));reject(()->new BundledResourceIndex(index(item("a\\\\b","game/a","3",""))));
        reject(()->new BundledResourceIndex(index(valid+","+item("advdata/bg/TEST.crx","game/other","3",""))));reject(()->new BundledResourceIndex(index(valid+","+item("other","GAME/TEST.JPG","3",""))));
        reject(()->new BundledResourceIndex(utf8("{\"schema\":2,\"files\":["+valid+"]}")));reject(()->new BundledResourceIndex(index("")));reject(()->new BundledResourceIndex(new byte[]{(byte)0xc3,(byte)0x28}));
        reject(()->new BundledResourceIndex(index(valid.replace("\"jpeg\"","\"png\""))));reject(()->new BundledResourceIndex(index(valid.replace("\"width\":3","\"width\":0"))));reject(()->new BundledResourceIndex(index(valid.replace("\"bpp\":24","\"bpp\":8"))));reject(()->new BundledResourceIndex(index(valid.replace("\"x\":-3","\"x\":-32769"))));
        reject(()->new BundledResourceIndex(index(valid.replace("\"width\":3","\"width\":65535").replace("\"height\":2","\"height\":65535"))));reject(()->new BundledResourceIndex(index(valid.replace(entry.sha256,"bad"))));reject(()->new BundledResourceIndex(index(item("a","game/a","0",image("")))));
        try{entries.paths().add("x");throw new AssertionError("Mutable index paths");}catch(UnsupportedOperationException expected){checks++;}try{entries.entries().clear();throw new AssertionError("Mutable index entries");}catch(UnsupportedOperationException expected){checks++;}reject(()->entries.entry("absent"));
        int[] pixels={0xff123456,0xff010203,0xffabcdef,0xfffedcba,0xff102030,0xff405060};Crx.Image rgb=Crx.fromArgb(-3,7,3,2,24,pixels);
        check(rgb.x==-3&&rgb.y==7&&rgb.width==3&&rgb.height==2&&rgb.bpp==24&&rgb.stride==12,"ARGB factory preserves source placement/depth and row alignment");check(Arrays.equals(pixels,rgb.argb(true)),"24-bit BGR and padded rows round-trip exact pixels");
        int[] alpha={0x01234567,0x8080abcd};check(Arrays.equals(Crx.fromArgb(0,0,2,1,32,alpha).argb(),alpha),"32-bit factory preserves alpha without color-key conversion");
        reject(()->Crx.fromArgb(0,0,2,1,24,alpha));reject(()->Crx.fromArgb(0,0,0,1,24,new int[0]));reject(()->Crx.fromArgb(0,0,2,1,8,new int[2]));reject(()->Crx.fromArgb(0,0,2,1,32,new int[1]));reject(()->Crx.fromArgb(32768,0,1,1,24,new int[1]));
        final byte[] crx=crx();final int[] decoded={0};GameResources.ImageStorage storage=new GameResources.ImageStorage(){
            public Set<String> paths(){return new LinkedHashSet<>(Arrays.asList("Advdata/BG/test.CRX","Advdata/BG/raw.CRX"));}
            public byte[] read(String path,int limit)throws IOException{if(crx.length>limit)throw new IOException("limit");return crx.clone();}
            public Archive.Source source(String path){return new Archive.Source(){public long size(){return crx.length;}public byte[] read(long at,int count)throws IOException{Binary.range(at,count,crx.length);return Arrays.copyOfRange(crx,(int)at,(int)at+count);}};}
            public Crx.Image decodedImage(String path)throws IOException{decoded[0]++;return path.endsWith("test.CRX")?Crx.fromArgb(-3,7,3,2,24,pixels):null;}
        };
        GameResources resources=new GameResources(storage);check(Arrays.equals(resources.image("advdata/bg/TEST.crx").argb(),pixels),"GameResources resolves path then uses optional platform decoded image");
        Crx.Image original=resources.image("Advdata/BG/raw.CRX");check(original.width==1&&original.height==1&&original.argb()[0]==0xff123456&&decoded[0]==2,"Raw indexed resources retain the original CRX decode path");
        check(Arrays.equals(resources.read("Advdata/BG/test.CRX",1024),crx),"Optional image decoding does not alter binary resource reads");
        return checks;
    }
    private static byte[] crx()throws IOException{
        ByteArrayOutputStream packed=new ByteArrayOutputStream();try(java.util.zip.DeflaterOutputStream out=new java.util.zip.DeflaterOutputStream(packed)){out.write(new byte[]{0,0x56,0x34,0x12});}
        byte[] body=packed.toByteArray(),result=new byte[20+body.length];result[0]='C';result[1]='R';result[2]='X';result[3]='G';result[8]=1;result[10]=1;result[12]=2;System.arraycopy(body,0,result,20,body.length);return result;
    }
}
