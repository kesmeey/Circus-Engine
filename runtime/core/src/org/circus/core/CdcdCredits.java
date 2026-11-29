package org.circus.core;
import java.io.*;

/**4053B0 arrays430108/15C/204/1B0/25C and405540 per-page script clock.
 * The portable presentation keeps the real pages/timings; ED00 animated header
 * and the original sixteen-step crossfade are a documented visual approximation. */
public final class CdcdCredits {
    public boolean active;public int variant,page;public long elapsed;
    private final long[] durations=new long[19];private final boolean[] completed=new boolean[5];
    public void prepare(int mode,Variables variables)throws IOException{if(mode<0||mode>4)throw new IOException("CDCD credits mode");variant=mode;page=0;elapsed=0;active=false;for(int n=0;n<durations.length;n++)durations[n]=variables.read(3,50+n)*1000L;}
    public void begin(int mode)throws IOException{if(mode<0||mode>4||mode!=variant)throw new IOException("CDCD credits prepared mode mismatch");active=true;}
    public int count(){return variant==2?19:18;}
    public String header(){return "abcd/ED/ED00";}
    public String image(){String prefix=variant==0?"DC":variant==1?"DC2":variant==2?"sukumizu2":variant==3?"kujira":"AR";return String.format(java.util.Locale.ROOT,"abcd/ED/%s_ED%02d",prefix,Math.min(count(),page+1));}
    public void elapse(long ms){if(!active)return;elapsed+=Math.max(0,ms);while(active&&elapsed>durations[page]){elapsed-=durations[page];page++;if(page>=count()){active=false;completed[variant]=true;page=count()-1;}}}
    public boolean complete(int mode){return completed[mode];}
    public void skip(){if(active&&completed[variant])active=false;}
    public void save(DataOutput out)throws IOException{out.writeBoolean(active);out.writeInt(variant);out.writeInt(page);out.writeLong(elapsed);for(long d:durations)out.writeLong(d);for(boolean b:completed)out.writeBoolean(b);}
    public void load(DataInput in)throws IOException{active=in.readBoolean();variant=in.readInt();page=in.readInt();elapsed=in.readLong();if(variant<0||variant>4||page<0||page>=count()||elapsed<0)throw new IOException("CDCD credits state");for(int n=0;n<durations.length;n++){durations[n]=in.readLong();if(durations[n]<0||durations[n]>255000)throw new IOException("CDCD credits duration");}for(int n=0;n<completed.length;n++)completed[n]=in.readBoolean();}
}
