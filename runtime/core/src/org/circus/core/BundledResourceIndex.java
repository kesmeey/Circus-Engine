package org.circus.core;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Signed-APK resource metadata. Contains paths and hashes, never original game data. */
public final class BundledResourceIndex {
    public static final int MAX_INDEX_BYTES=16*1024*1024;
    public static final class Image {
        public final int x,y,width,height,bpp;public final String encoding;
        Image(Map<?,?> value)throws IOException{
            x=(int)number(value,"x",Short.MIN_VALUE,Short.MAX_VALUE);y=(int)number(value,"y",Short.MIN_VALUE,Short.MAX_VALUE);
            width=(int)number(value,"width",1,65535);height=(int)number(value,"height",1,65535);bpp=(int)number(value,"bpp",24,32);
            encoding=text(value,"encoding");if((long)width*height>16777216L||bpp!=24&&bpp!=32||!encoding.equals("jpeg"))throw new IOException("Invalid bundled image metadata");
        }
    }
    public static final class Entry {
        public final String path,asset,sha256;public final long length;public final Image image;
        Entry(Map<?,?> value)throws IOException{
            path=path(value,"path");asset=path(value,"asset");length=number(value,"length",0,0xffffffffL);
            sha256=text(value,"sha256").toLowerCase(Locale.ROOT);if(!sha256.matches("[0-9a-f]{64}"))throw new IOException("Invalid bundled resource SHA256");
            Object metadata=value.get("image");if(value.containsKey("image")&&!(metadata instanceof Map))throw new IOException("Invalid bundled image metadata");
            image=metadata==null?null:new Image((Map<?,?>)metadata);if(image!=null&&length==0)throw new IOException("Empty bundled image");
        }
    }
    private final Map<String,Entry> entries=new LinkedHashMap<>();private final Set<String> paths;
    public BundledResourceIndex(byte[] json)throws IOException{
        if(json==null||json.length>MAX_INDEX_BYTES)throw new IOException("Bundled index size limit");String raw;
        try{raw=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(json)).toString();}catch(CharacterCodingException e){throw new IOException("Invalid bundled index UTF-8",e);}
        Object decoded=DataJson.parse(raw);if(!(decoded instanceof Map))throw new IOException("Invalid bundled index root");Map<?,?> root=(Map<?,?>)decoded;
        if(number(root,"schema",1,1)!=1)throw new IOException("Unsupported bundled index schema");Object files=root.get("files");if(!(files instanceof List)||((List<?>)files).isEmpty()||((List<?>)files).size()>100000)throw new IOException("Bundled index file count limit");
        Set<String> assets=new HashSet<>(),names=new LinkedHashSet<>();for(Object item:(List<?>)files){
            if(!(item instanceof Map))throw new IOException("Invalid bundled file entry");Entry entry=new Entry((Map<?,?>)item);String key=entry.path.toLowerCase(Locale.ROOT);
            if(entries.put(key,entry)!=null||!assets.add(entry.asset.toLowerCase(Locale.ROOT)))throw new IOException("Case-colliding bundled resource/asset");names.add(entry.path);
        }paths=Collections.unmodifiableSet(names);
    }
    public Set<String> paths(){return paths;}
    public List<Entry> entries(){return Collections.unmodifiableList(new ArrayList<>(entries.values()));}
    public Entry entry(String path)throws IOException{Entry entry=entries.get(Binary.safePath(path).toLowerCase(Locale.ROOT));if(entry==null)throw new FileNotFoundException(path);return entry;}
    private static String text(Map<?,?> value,String key)throws IOException{Object result=value.get(key);if(!(result instanceof String))throw new IOException("Invalid bundled index "+key);return(String)result;}
    private static String path(Map<?,?> value,String key)throws IOException{String result=text(value,key);if(!Binary.safePath(result).equals(result))throw new IOException("Noncanonical bundled "+key);for(int n=0;n<result.length();n++)if(Character.isISOControl(result.charAt(n)))throw new IOException("Invalid bundled path character");return result;}
    private static long number(Map<?,?> value,String key,long min,long max)throws IOException{Object result=value.get(key);if(!(result instanceof Number))throw new IOException("Invalid bundled index "+key);double n=((Number)result).doubleValue();if(Double.isNaN(n)||Double.isInfinite(n)||n!=Math.rint(n)||n<min||n>max)throw new IOException("Invalid bundled index "+key);return(long)n;}
}
