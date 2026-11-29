package org.circus.core;

import java.io.*;

/** Native407700 service13 /408530 /408D70 music browser.
 * Tables are read from the user's verified PE; no game titles are embedded. */
public final class Cdcd2Music {
    public static final int COUNT=62;
    private static final String PE_SHA="ed08704ee1aa6324bcdba8543e5636680cd3d272492be3e418be981fbe7bd3e1";
    public boolean active,playing;public int top,selected;
    public final int[] ids=new int[COUNT];public final String[] titles=new String[COUNT];
    public void start(Cdcd2Host host)throws IOException{
        if(!host.resources.profileId.equals("cdcd2-4d69"))throw new IOException("CDCD2 music profile");
        Dc2NativeData.Pe source=null;
        for(String candidate:host.resources.files.executableCandidates()){
            byte[] raw=host.resources.files.read(candidate,4*1024*1024);
            if(Binary.sha256(raw).equals(PE_SHA)){source=new Dc2NativeData.Pe(raw);break;}
        }
        if(source==null)throw new IOException("CDCD2 music mode requires the original CDCD2.exe data tables");
        for(int n=0;n<COUNT;n++){
            ids[n]=(int)Binary.u32(source.bytes,source.at(0x43d58c+n*4));
            if(ids[n]<0||ids[n]>=host.resources.names.table("music").size())throw new IOException("CDCD2 music table index");
            titles[n]=source.string(0x43d684+n*260);
        }
        active=true;playing=false;top=selected=0;
        host.ui.waiting=host.gridWaiting=host.textWaiting=host.presentationWaiting=false;
        host.command("dm.audio.music",new int[]{255,0},new byte[0]);
    }
    public int[] rectangle(int item){
        if(item<0||item>=14)throw new IllegalArgumentException("CDCD2 music control");
        if(item<10)return new int[]{172,168+34*item,628,200+34*item};
        return item==10?new int[]{640,169,672,209}:item==11?new int[]{640,465,672,505}:item==12?new int[]{328,512,480,576}:new int[]{584,528,752,568};
    }
    public int hit(int x,int y){for(int i=0;i<14;i++){int[] r=rectangle(i);if(x>r[0]&&x<r[2]&&y>r[1]&&y<r[3])return i;}return -1;}
    /** True requests the independently checked native OMAKE mode1 transfer. */
    public boolean click(Cdcd2Host host,int x,int y,boolean right)throws IOException{
        if(!active)return false;int item=right?13:hit(x,y);if(item<0)return false;
        host.command("dm.audio.sound",new int[]{138,0},new byte[0]);
        if(item==13){host.command("dm.audio.music",new int[]{255,0},new byte[0]);clear();return true;}
        if(item==10){top=Math.max(0,top-1);return false;}if(item==11){top=Math.min(COUNT-10,top+1);return false;}
        if(item==12&&playing){host.command("dm.audio.music",new int[]{255,0},new byte[0]);playing=false;return false;}
        if(item<10)selected=top+item;
        host.command("dm.audio.music",new int[]{ids[selected],0},new byte[0]);playing=true;return false;
    }
    public void clear(){active=playing=false;top=selected=0;}
    public void save(DataOutput out)throws IOException{out.writeBoolean(active);out.writeBoolean(playing);out.writeInt(top);out.writeInt(selected);for(int n=0;n<COUNT;n++){out.writeInt(ids[n]);out.writeUTF(titles[n]==null?"":titles[n]);}}
    public void load(DataInput in)throws IOException{active=in.readBoolean();playing=in.readBoolean();top=in.readInt();selected=in.readInt();if(top<0||top>COUNT-10||selected<0||selected>=COUNT)throw new IOException("CDCD2 music saved selection");for(int n=0;n<COUNT;n++){ids[n]=in.readInt();titles[n]=in.readUTF();if(ids[n]<0||ids[n]>=400||titles[n].length()>259)throw new IOException("CDCD2 music saved table");}}
}
