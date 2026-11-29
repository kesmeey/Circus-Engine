package org.circus.core;

import java.io.*;
import java.util.*;

/** Native extents/array boundaries, selective merge and cold persistence.
 * All fixtures are self-authored; game files are not embedded in tests. */
public final class CdcdProgressTests {
    private static int checks;
    private static final String[] IDS={"cdcd-3963","cdcd2-4d69"};
    private static final int[] SIZES={1748,1848};
    private interface Attempt{void run()throws Exception;}
    private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
    private static void reject(Attempt action,String reason)throws Exception{boolean failed=false;try{action.run();}catch(IOException expected){failed=true;}check(failed,reason);}
    private static GameResources files()throws IOException{return new GameResources(new GameResources.Storage(){
        public Set<String> paths(){return new HashSet<>(Arrays.asList("AdvData/DAT/NAMES.DAT","AdvData/SaveData/system.dat"));}
        public byte[] read(String path,int limit){return new byte[20];}
        public Archive.Source source(String path){return new Archive.Source(){public long size(){return 20;}public byte[] read(long at,int length)throws IOException{Binary.range(at,length,20);return new byte[length];}};}
    });}
    private static NativeProgress.Target target(int family)throws Exception{return new NativeProgress.Target(new CircusResources(files(),Profiles.get(IDS[family])),TextCodec.identity());}
    public static int run()throws Exception{
        checks=0;
        for(int family=0;family<2;family++){
            final int f=family;String id=IDS[f];int size=SIZES[f];
            check(NativeProgress.supports(id)&&NativeProgress.fileSize(id)==size,"Independent native size "+id);
            for(int length:new int[]{0,size-1,size+1,SIZES[1-f]})reject(()->NativeProgress.parse(id,new byte[length]),"Reject wrong native extent "+id);
            byte[] input=new byte[size];Arrays.fill(input,(byte)0xff);Arrays.fill(input,0xd4,0x6d4,(byte)0);
            // All unrelated native preferences/name/global bytes deliberately invalid as flags.
            input[0xd4]=input[0xd4+511]=input[0x2d4]=input[0x2d4+1023]=1;
            NativeProgress imported=NativeProgress.parse(id,input);
            check(imported.source.cg==2&&imported.source.scenes==2&&imported.source.music==0&&imported.source.completion==0,"Only reviewed fields counted "+id);
            NativeProgress.Target live=target(f);PcHost h=(PcHost)live.legacy;
            check(h.pc1==null,"No PC1 address owners in CDCD host");
            for(int n=0;n<100;n++)live.write(100,n,(n+21)&255);
            live.write(99,7,19);live.write(97,19,1);live.write(98,29,1);h.familyName="Keep";h.givenName="Mine";
            byte[] before=live.save();NativeProgress.Summary preview=imported.preview(live);
            check(preview.cg==2&&preview.scenes==2,"Preview checks source/target differences");check(Arrays.equals(before,live.save()),"Preview is read-only");
            Arrays.fill(input,(byte)0); // Parser must independently own its source.
            imported.apply(live);
            check(live.read(97,0)==1&&live.read(97,511)==1&&live.read(97,19)==1,"First/last/source and prior CG retained");
            check(live.read(98,0)==1&&live.read(98,1023)==1&&live.read(98,29)==1,"First/last/source and prior scene retained");
            for(int n=0;n<100;n++)check(live.read(100,n)==((n+21)&255),"Unrelated global unchanged "+id+":"+n);
            check(live.read(99,7)==19&&h.familyName.equals("Keep")&&h.givenName.equals("Mine"),"Phone preferences and names retained");
            byte[] merged=live.save();NativeProgress.Target cold=target(f);cold.load(merged);
            check(Arrays.equals(merged,cold.save()),"Cold persistent projection is byte-exact");
            check(imported.preview(cold).total==0&&imported.apply(cold).total==0&&Arrays.equals(merged,cold.save()),"Repeated import is idempotent");
            NativeProgress.Target wrong=target(1-f);byte[] wrongBefore=wrong.save();reject(()->imported.apply(wrong),"Reject other profile target");check(Arrays.equals(wrongBefore,wrong.save()),"Wrong target unchanged");
            for(int offset:new int[]{0xd4,0xd4+511,0x2d4,0x2d4+1023})for(int value:new int[]{2,128,255}){byte[] source=new byte[size];source[offset]=(byte)value;if(f==0){NativeProgress p=NativeProgress.parse(id,source);NativeProgress.Target fresh=target(f);p.apply(fresh);check(fresh.read(offset<0x2d4?97:98,offset-(offset<0x2d4?0xd4:0x2d4))==1,"CDCD unsigned positive source normalized");}else reject(()->NativeProgress.parse(id,source),"CDCD2 equality gate requires binary source");}
            check(NativeProgress.sourcePaths(files(),id).equals(Collections.singletonList("AdvData/SaveData/system.dat")),"Known source path");
        }
        return checks;
    }
    public static void main(String[] args)throws Exception{System.out.println("PASS "+run()+" CDCD progress checks");}
}
