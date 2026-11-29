package org.circus.core;
import java.io.*;
import java.util.*;

/** CDCD2 service19/409490 and409FE0: four cycling title backgrounds,
 * native atlas controls and named MAIN labels. No guessed script transfer. */
public final class Cdcd2Title {
    public boolean active,confirmation;
    private int background;
    private long elapsed;
    private static final int[][] RECTS={{344,216,456,248},{352,264,448,304},{344,312,456,352},{344,360,456,400},{320,408,480,448}};
    private static final String[] ACTIONS={"start","load","omake","config","@cdcd2title:exit"};
    public void clear(){active=confirmation=false;background=0;elapsed=0;}
    public void start(Cdcd2Host h)throws IOException {
        clear();active=true;h.remaining=0;h.presentationWaiting=h.textWaiting=h.gridWaiting=h.confirming=false;h.body=h.speaker="";h.ui.clearCurrent();h.grid.clear();h.list.clear();
        Arrays.fill(h.scene.slots,1,21,"");h.scene.backgroundX(0);h.scene.backgroundY(0);h.scene.slots[26]="system\\title_chip";h.scene.slots[27]="system\\yn_chip";
        publish(h);h.nextTicket();
    }
    private static Dc2Ui.Quad sprite(int x,int y,int sx,int sy,int width,int height,int slot,int state){Dc2Ui.Quad q=new Dc2Ui.Quad();q.x=x;q.y=y;q.sx=sx;q.sy=sy;q.width=width;q.height=height;q.flags=slot;q.state=state;return q;}
    private static Dc2Ui.Button button(int[] r,String action,int slot,int sx,int normal,int hover,int pressed){
        Dc2Ui.Button b=new Dc2Ui.Button();b.left=r[0];b.top=r[1];b.right=r[2];b.bottom=r[3];b.action=action;b.hoverSound=139;b.clickSound=138;
        for(int n=0;n<3;n++)b.sprites.add(sprite(b.left,b.top,sx,n==0?normal:n==1?hover:pressed,b.right-b.left,slot==26?32:b.bottom-b.top,slot,n));return b;
    }
    public void publish(Cdcd2Host h)throws IOException {
        h.scene.slots[1]=String.format(Locale.ROOT,"system\\title_back%02d",background);h.ui.quads.clear();h.ui.buttons.clear();h.ui.waiting=true;h.ui.actions[0]=h.ui.actions[1]="";
        if(confirmation){
            h.ui.quads.add(sprite(288,232,0,0,224,136,27,0));h.ui.quads.add(sprite(288,232,224,136,224,48,27,0));
            h.ui.buttons.add(button(new int[]{320,304,392,344},"yes_end",27,224,0,40,40));
            h.ui.buttons.add(button(new int[]{408,304,480,344},"@cdcd2title:cancel",27,296,0,40,40));
        }else{
            int[] sx={0,112,208,320,432};
            for(int n=0;n<RECTS.length;n++)h.ui.buttons.add(button(RECTS[n],ACTIONS[n],26,sx[n],0,32,64));
        }
        h.scene.publish(h.ui,0,0);
    }
    public void elapse(Cdcd2Host h,long millis)throws IOException {
        if(!active||confirmation)return;elapsed+=Math.max(0,millis);
        // Native polls coalesce missed deadlines rather than catching up.
        if(elapsed>1000){background=(background+1)%4;elapsed=0;publish(h);}
    }
    public boolean internal(Cdcd2Host h,long ticket,int button)throws IOException {
        if(!active||ticket!=h.waitTicket())return false;
        if(button<0){if(confirmation){confirmation=false;publish(h);}return true;}
        if(button>=h.ui.buttons.size())throw new IOException("CDCD2 title button index");
        String action=h.ui.buttons.get(button).action;
        if(action.equals("@cdcd2title:exit")){
            h.play(1,h.resources.named("sound",138),false);int who=h.read(100,10);String[] voice={"kko","nnk","aym","nmu","eur"};
            if(who>=0&&who<voice.length)h.playVoice("voice\\"+voice[who]+"\\sys_"+voice[who]+"_07");
            confirmation=true;publish(h);return true;
        }
        if(action.equals("@cdcd2title:cancel")){h.play(1,h.resources.named("sound",138),false);confirmation=false;publish(h);return true;}
        return false;
    }
    public void save(DataOutput out)throws IOException{out.writeInt(0x43325431);out.writeBoolean(active);out.writeBoolean(confirmation);out.writeInt(background);out.writeLong(elapsed);}
    public void load(DataInput in)throws IOException{if(in.readInt()!=0x43325431)throw new IOException("CDCD2 title state version");active=in.readBoolean();confirmation=in.readBoolean();background=in.readInt();elapsed=in.readLong();if(background<0||background>3||elapsed<0||elapsed>1000||confirmation&&!active)throw new IOException("CDCD2 title state range");}
}
