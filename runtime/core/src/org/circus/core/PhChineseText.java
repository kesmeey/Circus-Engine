package org.circus.core;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Derive the exact PH localization font substitution from cmap alone.
 * No font/character table is embedded; post3 glyphnames are not evidence. */
public final class PhChineseText {
    static final String PROFILE="dc4ph-abb6";
    static final String FONT_SHA="b0b9da0ea65937f801880819198ff62f6af1dffe04851416999fb37a91b8a171";
    static final String MES_SHA="8ec3b4694719fba16a8bf08a43e5aede24a0e041cd788db911ddad554f054e51";
    static final String MAP_SHA="b293c82a9b1c507f99ec11d07ff99c3f631c86f8d30ad77f1b02d405b2978b5e";
    static final Charset CP932=Binary.SJIS;
    static String sha(byte[] bytes){return Binary.sha256(bytes);}
    /** Strict JIS X0208 repertoire via stable Windows31j byte ranges, excluding
     * NEC87/vendorED/EE/FA..FC/PUAF0..F9. Six historical Unicode assignments
     * are corrected explicitly. ASCIIyen/overline aliases must roundtrip. */
    static boolean strictJis(int cp){
        switch(cp){
        case 0x00a2:case 0x00a3:case 0x00ac:case 0x2016:case 0x2212:case 0x301c:return true;
        case 0xffe0:case 0xffe1:case 0xffe2:case 0x2225:case 0xff0d:case 0xff5e:return false;
        default:break;
        }
        if(cp<0||cp>0xffff||cp>=0xd800&&cp<=0xdfff)return false;
        try{
            String one=String.valueOf((char)cp);ByteBuffer encoded=CP932.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(one));
            byte[] b=new byte[encoded.remaining()];encoded.get(b);
            String back=CP932.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();if(!back.equals(one))return false;
            if(b.length==1){int x=b[0]&255;return x<=0x7f||x>=0xa1&&x<=0xdf;}
            if(b.length!=2)return false;int lead=b[0]&255,trail=b[1]&255;
            return (lead>=0x81&&lead<=0x9f&&lead!=0x87||lead>=0xe0&&lead<=0xea)&&(trail>=0x40&&trail<=0x7e||trail>=0x80&&trail<=0xfc)&&(lead!=0xea||trail<=0xa4);
        }catch(CharacterCodingException e){return false;}
    }
    static void range(byte[] bytes,long at,long length)throws IOException{Binary.range(at,length,bytes.length);}
    static int u16(byte[] b,int at)throws IOException{range(b,at,2);return(b[at]&255)<<8|b[at+1]&255;}
    static long u32(byte[] b,int at)throws IOException{range(b,at,4);return((long)u16(b,at)<<16)|u16(b,at+2);}
    static final class Result {
        final SortedMap<Integer,Integer> map;final String source,target,fingerprint;final int entries;
        Result(SortedMap<Integer,Integer> pairs,int entries)throws IOException{map=Collections.unmodifiableSortedMap(pairs);this.entries=entries;StringBuilder s=new StringBuilder(),t=new StringBuilder();ByteArrayOutputStream raw=new ByteArrayOutputStream();DataOutputStream wire=new DataOutputStream(raw);for(Map.Entry<Integer,Integer> e:pairs.entrySet()){s.appendCodePoint(e.getKey());t.appendCodePoint(e.getValue());wire.writeInt(e.getKey());wire.writeInt(e.getValue());}source=s.toString();target=t.toString();fingerprint=sha(raw.toByteArray());}
    }
    private PhChineseText(){}
    /** Optional auto map for this exact localizedfont and mainMES. The caller
     * owns explicit disable/JSON precedence. Resource names never use thismap. */
    public static TextCodec detect(GameResources files,Profile profile)throws IOException{
        if(profile==null||!PROFILE.equals(profile.id))return null;
        try{
            byte[] mes=files.read("AdvData/MES/dc4_kyo20190204a1.mes",2*1024*1024);
            if(!MES_SHA.equals(Binary.sha256(mes)))return null;
            byte[] font=files.read("lanlan.ttf",16*1024*1024);
            Result result=authenticated(profile.id,mes,font);
            return result==null?null:new TextCodec(result.source,result.target);
        }catch(FileNotFoundException missing){return null;}
    }
    static Result authenticated(String profile,byte[] mes,byte[] font)throws IOException{
        if(!PROFILE.equals(profile)||!MES_SHA.equals(sha(mes))||!FONT_SHA.equals(sha(font)))return null;
        Result result=parse(font);if(result.map.size()!=2999||!result.fingerprint.equals(MAP_SHA))throw new IOException("Known-font mapping mismatch count="+result.map.size()+" fingerprint="+result.fingerprint);return result;
    }
    /** Package-private parser for self-authored format4 fixtures. Shipping caller
     * must enter through detect's profile+MES+font exact identity guards. */
    static Result parse(byte[] font)throws IOException{
        if(font.length>16*1024*1024||u32(font,0)!=0x00010000L)throw new IOException("TTF signature/size");int count=u16(font,4);if(count<=0||count>64)throw new IOException("TTF tablecount");range(font,12,16L*count);int cmap=-1,cmapLength=0;
        for(int n=0;n<count;n++){int at=12+n*16;if(u32(font,at)==0x636d6170L){if(cmap>=0)throw new IOException("Duplicate cmap table");long off=u32(font,at+8),len=u32(font,at+12);range(font,off,len);cmap=(int)off;cmapLength=(int)len;}}
        if(cmap<0||cmapLength<4||u16(font,cmap)!=0)throw new IOException("TTF cmap header");int tables=u16(font,cmap+2);if(4L+8L*tables>cmapLength)throw new IOException("TTF cmap directory");int selected=-1;
        for(int n=0;n<tables;n++){int at=cmap+4+n*8;if(u16(font,at)==3&&u16(font,at+2)==1){if(selected>=0)throw new IOException("Ambiguous Windows Unicode cmap");long rel=u32(font,at+4);if(rel>cmapLength-4)throw new IOException("TTF cmap subtable offset");selected=cmap+(int)rel;}}
        if(selected<0||u16(font,selected)!=4)throw new IOException("Windows Unicode format4 required");int length=u16(font,selected+2);if(length<16||selected+length>cmap+cmapLength)throw new IOException("TTF format4 length");int segX2=u16(font,selected+6);if(segX2<2||(segX2&1)!=0||16L+4L*segX2>length)throw new IOException("TTF format4 segments");int segments=segX2/2,end=selected+14,start=end+segX2+2,delta=start+segX2,ro=delta+segX2,last=-1,entries=0;Map<Integer,List<Integer>> byGid=new TreeMap<>();
        for(int n=0;n<segments;n++){int to=u16(font,end+2*n),from=u16(font,start+2*n),offset=u16(font,ro+2*n),d=u16(font,delta+2*n);if(from>to||from<=last)throw new IOException("Unordered cmap segment");last=to;
            for(int cp=from;cp<=to&&cp!=0xffff;cp++){int gid;if(offset==0)gid=(cp+d)&65535;else{long pos=(long)ro+2*n+offset+2L*(cp-from);if(pos<selected||pos+2>selected+length)throw new IOException("TTF glyphIdArray range");gid=u16(font,(int)pos);if(gid!=0)gid=(gid+d)&65535;}if(gid==0)continue;entries++;List<Integer> list=byGid.get(gid);if(list==null){list=new ArrayList<>();byGid.put(gid,list);}list.add(cp);}}
        SortedMap<Integer,Integer> mapping=new TreeMap<>();for(List<Integer> codes:byGid.values()){if(codes.size()==1)continue;if(codes.size()!=2)continue;int a=codes.get(0),b=codes.get(1);boolean x=strictJis(a),y=strictJis(b);if(x==y)continue;mapping.put(x?a:b,x?b:a);}return new Result(mapping,entries);
    }
}
