package org.circus.core;
import java.io.*;
/** CDCD2 async pan:419AF0/419B50 and40ms SetTimer40C1D0.
 * Native blocked-composition flags are approximated by the portable transition. */
public final class Cdcd2Pan {
    public int targetX,targetY,step=1,period=1,countdown=1,phase;
    public boolean active;
    public void target(int x,int y){targetX=x;targetY=y;}
    public void start(int strength){active=true;step=(strength&128)==0?strength:1;period=(strength&128)==0?1:strength&127;countdown=period;phase=0;}
    public void clear(){active=false;step=period=countdown=1;phase=0;}
    private static int approach(int value,int target,int by){return value<target?(int)Math.min((long)target,(long)value+by):value>target?(int)Math.max((long)target,(long)value-by):value;}
    public void elapse(Cdcd2Host h,long millis){
        if(!active)return;long delta=Math.max(0,millis);boolean due=delta>=40||phase+delta%40>=40;phase=(int)((phase+delta%40)%40);if(!due)return;
        if(h.scene.backgroundX()==targetX&&h.scene.backgroundY()==targetY){clear();return;}
        if(h.scene.transitionRemaining>0)return;if(countdown>1){countdown--;return;}countdown=period;
        h.scene.backgroundX(approach(h.scene.backgroundX(),targetX,step));h.scene.backgroundY(approach(h.scene.backgroundY(),targetY,step));h.scene.shown.x=h.scene.backgroundX();h.scene.shown.y=h.scene.backgroundY();
    }
    public void save(DataOutput out)throws IOException{out.writeInt(0x43325031);out.writeBoolean(active);for(int n:new int[]{targetX,targetY,step,period,countdown,phase})out.writeInt(n);}
    public void load(DataInput in)throws IOException{if(in.readInt()!=0x43325031)throw new IOException("CDCD2 pan state version");active=in.readBoolean();targetX=in.readInt();targetY=in.readInt();step=in.readInt();period=in.readInt();countdown=in.readInt();phase=in.readInt();if(step<0||step>127||period<0||period>127||countdown<0||countdown>127||phase<0||phase>=40||targetX<Short.MIN_VALUE||targetX>Short.MAX_VALUE||targetY<Short.MIN_VALUE||targetY>Short.MAX_VALUE)throw new IOException("CDCD2 pan state range");}
}
