package org.circus.runtime;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.system.ErrnoException;
import android.system.Os;
import java.io.*;
import java.security.*;
import java.util.*;
import org.circus.core.*;

/** Reads STORED game assets directly from the installed APK. Never extracts them. */
public final class BundledGameStorage implements GameResources.ImageStorage {
    public static final String INDEX="bundled/index.json";
    private final AssetManager assets;private final BundledResourceIndex index;
    public BundledGameStorage(AssetManager assets)throws IOException{
        this.assets=assets;try(InputStream in=assets.open(INDEX)){index=new BundledResourceIndex(Binary.read(in,BundledResourceIndex.MAX_INDEX_BYTES));}
    }
    public Set<String> paths(){return index.paths();}
    public BundledResourceIndex index(){return index;}
    private AssetFileDescriptor open(BundledResourceIndex.Entry entry)throws IOException{
        AssetFileDescriptor fd=assets.openFd(entry.asset);if(fd.getLength()!=entry.length||fd.getStartOffset()<0){fd.close();throw new IOException("Bundled resource length differs from index: "+entry.path);}try{Binary.range(fd.getStartOffset(),entry.length,Long.MAX_VALUE);}catch(IOException failure){fd.close();throw failure;}return fd;
    }
    private static byte[] pread(AssetFileDescriptor fd,long at,int count,long size)throws IOException{
        Binary.range(at,count,size);byte[] result=new byte[count];int done=0;
        while(done<count){int got;try{got=Os.pread(fd.getFileDescriptor(),result,done,count-done,fd.getStartOffset()+at+done);}catch(ErrnoException e){throw new IOException("Cannot read installed game asset",e);}if(got<=0)throw new EOFException("Short installed game asset");done+=got;}return result;
    }
    private static void verify(BundledResourceIndex.Entry entry,byte[] bytes)throws IOException{if(!Binary.sha256(bytes).equals(entry.sha256))throw new IOException("Bundled resource SHA256 mismatch: "+entry.path);}
    public byte[] read(String path,int limit)throws IOException{
        BundledResourceIndex.Entry entry=index.entry(path);if(limit<0||entry.length>limit)throw new IOException("Bundled resource exceeds read limit: "+path);
        try(AssetFileDescriptor fd=open(entry)){byte[] result=pread(fd,0,(int)entry.length,entry.length);verify(entry,result);return result;}
    }
    public Archive.Source source(String path)throws IOException{
        final BundledResourceIndex.Entry entry=index.entry(path);
        return new Archive.Source(){
            public long size(){return entry.length;}
            public Archive.Reader openReader()throws IOException{
                final AssetFileDescriptor fd=open(entry);return new Archive.Reader(){private boolean closed;
                    public long size(){return entry.length;}
                    public byte[] read(long at,int count)throws IOException{if(closed)throw new IOException("Bundled reader is closed");byte[] result=pread(fd,at,count,entry.length);if(at==0&&count==entry.length)verify(entry,result);return result;}
                    public void close()throws IOException{if(!closed){closed=true;fd.close();}}
                };
            }
            public byte[] read(long at,int count)throws IOException{try(Archive.Reader reader=openReader()){return reader.read(at,count);}}
            public void copyTo(long at,long count,OutputStream out)throws IOException{try(Archive.Reader reader=openReader()){Binary.range(at,count,entry.length);for(long copied=0;copied<count;){int n=(int)Math.min(65536,count-copied);out.write(reader.read(at+copied,n));copied+=n;}}}
        };
    }
    private InputStream stream(BundledResourceIndex.Entry entry)throws IOException{
        AssetFileDescriptor fd=open(entry);try{return fd.createInputStream();}catch(IOException|RuntimeException failure){fd.close();throw failure;}
    }
    /** BitmapFactory may skip JPEG metadata; read skipped bytes through the hash too. */
    private static final class Hashed extends FilterInputStream {
        final MessageDigest hash;
        Hashed(InputStream in)throws IOException{super(in);try{hash=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
        public int read()throws IOException{int result=in.read();if(result>=0)hash.update((byte)result);return result;}
        public int read(byte[] bytes,int at,int count)throws IOException{int n=in.read(bytes,at,count);if(n>0)hash.update(bytes,at,n);return n;}
        public long skip(long count)throws IOException{byte[] bytes=new byte[(int)Math.min(16384,Math.max(0,count))];long done=0;while(done<count){int n=read(bytes,0,(int)Math.min(bytes.length,count-done));if(n<0)break;if(n==0)throw new IOException("JPEG stream did not advance");done+=n;}return done;}
        public boolean markSupported(){return false;}
    }
    public Crx.Image decodedImage(String path)throws IOException{
        BundledResourceIndex.Entry entry=index.entry(path);if(entry.image==null)return null;BundledResourceIndex.Image metadata=entry.image;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;bounds.inScaled=false;
        try(InputStream in=stream(entry)){BitmapFactory.decodeStream(in,null,bounds);}
        if(bounds.outWidth!=metadata.width||bounds.outHeight!=metadata.height||!"image/jpeg".equals(bounds.outMimeType))throw new IOException("Packaged JPEG geometry/encoding differs from index: "+path);
        BitmapFactory.Options options=new BitmapFactory.Options();options.inScaled=false;options.inPreferredConfig=Bitmap.Config.ARGB_8888;Bitmap bitmap=null;
        try(Hashed in=new Hashed(stream(entry))){
            bitmap=BitmapFactory.decodeStream(in,null,options);byte[] tail=new byte[16384];while(in.read(tail)!=-1){}
            if(!Binary.hex(in.hash.digest()).equals(entry.sha256))throw new IOException("Bundled JPEG SHA256 mismatch: "+path);
            if(bitmap==null||bitmap.getWidth()!=metadata.width||bitmap.getHeight()!=metadata.height)throw new IOException("Cannot decode packaged JPEG: "+path);
            int[] pixels=new int[metadata.width*metadata.height];bitmap.getPixels(pixels,0,metadata.width,0,0,metadata.width,metadata.height);
            for(int n=0;n<pixels.length;n++){
                int color=pixels[n];if((color>>>24)!=255)throw new IOException("Packaged JPEG violates opaque contract: "+path);
                // The original converted image was opaque and contained no
                // color key. JPEG rounding must not create a transparent hole.
                if((color&0xffffff)==0xff00ff)pixels[n]=0xffff00fe;
            }
            return Crx.fromArgb(metadata.x,metadata.y,metadata.width,metadata.height,metadata.bpp,pixels);
        }finally{if(bitmap!=null)bitmap.recycle();}
    }
}
