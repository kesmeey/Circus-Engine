package org.circus.core;
import java.io.*;
import java.util.*;

/** CDCD2 407C90/407E20 ending slideshow. Native binary32 clocks and actual
 * per-game image sequence are retained. The portable presentation commits each
 * page directly; the native16-poll alpha blend is a declared visual approximation. */
public final class Cdcd2Credits {
    public boolean prepared,active;
    public int variant,page;
    public long elapsed;
    private static final int[] SPEED_BITS={0x38911603,0x38bd5383,0x38c03d2b,0x38dff7ba};
    public void clear(){prepared=active=false;variant=page=0;elapsed=0;}
    public void prepare(Cdcd2Host host)throws IOException{clear();variant=host.variables.read(0,7);if(variant<0||variant>3)throw new IOException("CDCD2 ending game selector");prepared=true;}
    public int count(){return variant==1?13:11;}
    public float speed(){return Float.intBitsToFloat(SPEED_BITS[variant]);}
    public String image(){return image(Math.min(page,count()-1));}
    public String image(int index){
        if(index<0||index>=count())throw new IllegalArgumentException("CDCD2 ending page");
        if(variant==1&&index==0)return "bg\\black";
        String[] prefix={"dc_end","d2_end","hm_end","ef_end"};return String.format(Locale.ROOT,"system\\%s%02d",prefix[variant],variant==1?index:index+1);
    }
    public void start(Cdcd2Host host)throws IOException {
        if(!prepared)throw new IOException("CDCD2 ending service11 without service10");active=true;page=0;host.body=host.speaker="";host.ui.clearCurrent();host.grid.clear();host.list.clear();host.remaining=0;host.textWaiting=host.presentationWaiting=host.gridWaiting=host.confirming=false;Arrays.fill(host.scene.slots,1,21,"");host.scene.backgroundX(0);host.scene.backgroundY(0);publish(host);host.nextTicket();
    }
    private void publish(Cdcd2Host host)throws IOException {host.scene.slots[1]=image();host.scene.publish(host.ui,0,0);}
    public void elapse(Cdcd2Host host,long millis)throws IOException {
        if(!prepared)return;elapsed=Math.addExact(elapsed,Math.max(0,millis));if(!active)return;
        int next=(int)((float)elapsed*speed());if(variant==1&&next==0&&elapsed>5200)next=1;
        if(next>=count()){page=count()-1;publish(host);active=prepared=false;host.write(100,5,1);return;}
        if(next!=page){page=next;publish(host);}
    }
    public boolean input(Cdcd2Host host,boolean right)throws IOException {if(active&&right&&host.read(100,5)==1){active=prepared=false;host.write(100,5,1);return true;}return false;}
    public void save(DataOutput out)throws IOException {out.writeInt(0x43434531);out.writeBoolean(prepared);out.writeBoolean(active);out.writeInt(variant);out.writeInt(page);out.writeLong(elapsed);}
    public void load(DataInput in)throws IOException {if(in.readInt()!=0x43434531)throw new IOException("CDCD2 credits state version");prepared=in.readBoolean();active=in.readBoolean();variant=in.readInt();page=in.readInt();elapsed=in.readLong();if(variant<0||variant>3||page<0||page>=count()||elapsed<0||active&&!prepared)throw new IOException("CDCD2 credits state range");}
}
