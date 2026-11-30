package org.circus.core;

import java.util.*;
import java.util.function.ToLongFunction;

/** Portable decoded-image acceleration only. Pixel/state owners remain with
 *the image and engine. Limit bytes as well as entries, leaving decode and
 *ARGB-construction headroom instead of retaining forty-eight large atlases. */
public final class DesktopImageCache<V> {
    private static final long MIB=1024L*1024;
    private static final class Entry<V>{final V value;final long bytes;Entry(V value,long bytes){this.value=value;this.bytes=bytes;}}
    private final LinkedHashMap<String,Entry<V>> entries=new LinkedHashMap<>(32,.75f,true);
    private final long limit,constructionLimit;private final int maximum;private final ToLongFunction<V> weight;
    private long retained;
    public DesktopImageCache(ToLongFunction<V> weight){this(Math.min(32*MIB,Runtime.getRuntime().maxMemory()/8),48,weight);}
    DesktopImageCache(long limit,int maximum,ToLongFunction<V> weight){this(limit,limit,maximum,weight);}
    private DesktopImageCache(long limit,long constructionLimit,int maximum,ToLongFunction<V> weight){if(limit<0||constructionLimit<limit||maximum<1||weight==null)throw new IllegalArgumentException("image cache budget/weight");this.limit=limit;this.constructionLimit=constructionLimit;this.maximum=maximum;this.weight=weight;}
    /** Decode buffers are temporary. Do not evict a fitting live scene merely
     * because another image temporarily needs its raw/ARGB construction planes. */
    public static <V> DesktopImageCache<V> forScene(ToLongFunction<V> weight){long heap=Runtime.getRuntime().maxMemory(),retained=Math.min(32*MIB,heap/8);return new DesktopImageCache<>(retained,Math.max(retained,Math.min(heap/2,retained*3)),48,weight);}
    public V get(String key){Entry<V> value=entries.get(key);return value==null?null:value.value;}
    /** Raw decoding occurs before its exact size is known. */
    public void beforeLoad(){trim(constructionLimit==limit?limit/2:limit);}
    /** Include temporary ARGB conversion buffers in the caller's estimate. */
    public void reserve(long upcoming){if(upcoming<0)throw new IllegalArgumentException("negative image construction bytes");trim(upcoming>=constructionLimit?0:constructionLimit-upcoming);}
    public void put(String key,V value){if(key==null||value==null)throw new IllegalArgumentException("image cache entry");long bytes=weight.applyAsLong(value);if(bytes<0)throw new IllegalArgumentException("negative image resident bytes");Entry<V> old=entries.remove(key);if(old!=null)retained-=old.bytes;if(bytes>limit)return;trim(limit-bytes);while(entries.size()>=maximum)evict();entries.put(key,new Entry<>(value,bytes));retained+=bytes;}
    private void trim(long target){while(retained>target&&!entries.isEmpty())evict();}
    private void evict(){Iterator<Map.Entry<String,Entry<V>>> at=entries.entrySet().iterator();Map.Entry<String,Entry<V>> value=at.next();retained-=value.getValue().bytes;at.remove();}
    long retainedBytes(){return retained;}long limitBytes(){return limit;}int size(){return entries.size();}
}
