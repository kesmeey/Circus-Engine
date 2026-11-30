package org.circus.core;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.*;
import javax.imageio.stream.ImageOutputStream;

/** Offline, explicitly lossy PH background preparation. Never writes source game files. */
public final class PhAssetTranscodeAudit {
    private PhAssetTranscodeAudit() {}
    private static boolean opaqueWithoutKey(int[] pixels) {
        for (int pixel : pixels) if ((pixel >>> 24) != 255 || (pixel & 0xffffff) == 0xff00ff) return false;
        return true;
    }
    private static byte[] jpeg(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) throw new IOException("No JPEG encoder available");
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        // Memory-backed output avoids ImageIO's implicit disk cache.
        try (ImageOutputStream output = new javax.imageio.stream.MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            ImageWriteParam options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            options.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), options);
            output.flush();
        } finally { writer.dispose(); }
        return bytes.toByteArray();
    }
    private static Map<String,Object> convert(Path root, Path output, Path source, float quality) throws IOException {
        String relative = root.relativize(source).toString().replace('\\','/');
        byte[] raw = Files.readAllBytes(source);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("path", relative);
        result.put("source_bytes", raw.length);
        result.put("source_sha256", Binary.sha256(raw));
        result.put("converted", false);
        Crx.Image decoded;
        try { decoded = Crx.plain(raw); }
        catch (IOException unsupported) {
            result.put("decision", "keep-original-decode-failed");
            result.put("decode_error", unsupported.toString());
            return result;
        }
        result.put("geometry", Json.obj("x",decoded.x,"y",decoded.y,"width",decoded.width,"height",decoded.height,"bpp",decoded.bpp));
        if (decoded.bpp != 24 && decoded.bpp != 32) {
            result.put("decision", "keep-original-indexed");
            return result;
        }
        int[] original = decoded.argb();
        if (!opaqueWithoutKey(original)) {
            result.put("decision", "keep-original-alpha-or-magenta");
            return result;
        }
        BufferedImage image = new BufferedImage(decoded.width, decoded.height, BufferedImage.TYPE_INT_RGB);
        byte[] packed;
        try {
            image.setRGB(0,0,decoded.width,decoded.height,original,0,decoded.width);
            packed = jpeg(image, quality);
        } finally { image.flush(); }
        if (packed.length >= raw.length) {
            result.put("decision", "keep-original-no-byte-saving");
            return result;
        }
        BufferedImage checked = ImageIO.read(new ByteArrayInputStream(packed));
        if (checked == null) throw new IOException("Encoder produced undecodable JPEG: "+relative);
        int[] reconstructed;
        try {
            if (checked.getWidth()!=decoded.width || checked.getHeight()!=decoded.height) throw new IOException("JPEG dimensions changed: "+relative);
            reconstructed=checked.getRGB(0,0,decoded.width,decoded.height,null,0,decoded.width);
        } finally { checked.flush(); }
        // Lossy encoding itself can introduce exact magenta. Native 24-bit
        // blitters treat it as a transparent key, so reject those candidates.
        if (!opaqueWithoutKey(reconstructed)) {
            result.put("decision", "keep-original-jpeg-introduced-magenta");
            return result;
        }
        long squared=0, channels=0;
        for (int y=0;y<decoded.height;y+=4) for(int x=0;x<decoded.width;x+=4) {
            int at=y*decoded.width+x;
            for(int shift=0;shift<=16;shift+=8) {int difference=((original[at]>>>shift)&255)-((reconstructed[at]>>>shift)&255);squared+=(long)difference*difference;channels++;}
        }
        String changed=relative.substring(0,relative.lastIndexOf('.'))+".jpg";
        Path target=output.resolve("changed").resolve(changed).normalize();
        if (!target.startsWith(output) || Files.exists(target)) throw new IOException("Unsafe/existing transcode destination: "+target);
        Files.createDirectories(target.getParent());
        // Files.write(byte[]) uses small NIO chunks on some Windows providers;
        // one FileOutputStream write avoids pathological removable-drive I/O.
        if(!target.toFile().createNewFile())throw new IOException("Existing transcode destination: "+target);
        try(OutputStream file=new FileOutputStream(target.toFile())){file.write(packed);}
        result.put("converted",true);
        result.put("decision","same-size-jpeg-quality-"+quality);
        result.put("output_relative", "changed/"+changed);
        result.put("output_bytes",packed.length);
        result.put("output_sha256",Binary.sha256(packed));
        result.put("sampled_RGB_MSE",channels==0?0:(double)squared/channels);
        result.put("image",Json.obj("x",decoded.x,"y",decoded.y,"width",decoded.width,"height",decoded.height,"bpp",decoded.bpp,"encoding","jpeg"));
        return result;
    }
    public static void main(String[] args) throws Exception {
        if(args.length<3||args.length>5)throw new IllegalArgumentException("game-root output-directory quality[0..1] [workers] [sample-count;0=all]");
        Path root=Paths.get(args[0]).toRealPath(),output=Paths.get(args[1]).toAbsolutePath().normalize();
        if(output.startsWith(root))throw new IOException("Transcodes must be outside the original game directory");
        float quality=Float.parseFloat(args[2]);if(!(quality>0&&quality<=1))throw new IOException("JPEG quality must be0<q<=1");
        int workers=args.length>3?Integer.parseInt(args[3]):3,sample=args.length>4?Integer.parseInt(args[4]):0;
        if(workers<1||workers>4||sample<0)throw new IOException("Workers1..4, sample>=0 required");
        Files.createDirectories(output);Path report=output.resolve("bg-transcodes.json");if(Files.exists(report))throw new IOException("Refusing to overwrite completed transcode report");
        List<Path> all=new ArrayList<>();Path bg=root.resolve("Advdata/GRP/BG");
        try(java.util.stream.Stream<Path> walk=Files.walk(bg)){walk.filter(Files::isRegularFile).filter(p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".crx")).filter(p->!p.toString().toLowerCase(Locale.ROOT).contains(File.separator+".dav"+File.separator)).forEach(all::add);}
        all.sort(Comparator.comparing(Path::toString));List<Path> chosen=all;
        if(sample>0&&sample<all.size()){chosen=new ArrayList<>();for(int n=0;n<sample;n++)chosen.add(all.get((int)((long)n*all.size()/sample)));}
        ExecutorService pool=Executors.newFixedThreadPool(workers);List<Future<Map<String,Object>>> pending=new ArrayList<>();
        for(final Path path:chosen)pending.add(pool.submit(()->convert(root,output,path,quality)));
        List<Map<String,Object>> results=new ArrayList<>();long before=0,after=0;int changed=0;
        try {
            for(int n=0;n<pending.size();n++){
                Map<String,Object> entry=pending.get(n).get();results.add(entry);long size=((Number)entry.get("source_bytes")).longValue();before+=size;
                if(Boolean.TRUE.equals(entry.get("converted"))){changed++;after+=((Number)entry.get("output_bytes")).longValue();}else after+=size;
                if((n+1)%20==0||n+1==pending.size())System.out.println("BG "+(n+1)+"/"+pending.size()+" converted="+changed+" saved="+(before-after));
            }
        } finally {pool.shutdownNow();}
        Map<String,Object> summary=Json.obj("schema",1,"quality",quality,"workers",workers,"all_BG_files",all.size(),"processed_BG_files",results.size(),"converted_BG_files",changed,"source_BG_bytes",before,"output_BG_bytes",after,"saved_bytes",before-after,"original_game_written",false,"dimension_scaling",false,"results",results);
        Files.write(report,(Json.text(summary)+"\n").getBytes("UTF-8"),StandardOpenOption.CREATE_NEW);
        System.out.println("PASS "+results.size()+" BG inspected; "+changed+" converted; "+(before-after)+" bytes saved");
    }
}
