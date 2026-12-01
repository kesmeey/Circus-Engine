package org.circus.core;

import java.io.*;

/** PH notice templates and confirmation input ownership. */
public final class Dc4NoticeTests {
    private static int checks;
    private static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    private static Dc3Ui.Sprite sprite(String name,int state){Dc3Ui.Sprite s=new Dc3Ui.Sprite();s.state=state;s.quad.resource=name;s.quad.width=100;s.quad.height=40;return s;}
    private static void gridConfirmation()throws Exception{
        Dc4Host h=new Dc4Host(null,TextCodec.identity(),true);
        h.attach(new Variables(h,Variables.Model.BYTE_WRAP));h.ui.exactCheckboxFlags(false);
        h.ui.button(new int[]{0,0,100,40},"");
        h.ui.last().sprites.add(sprite("backdrop",99));
        for(int i=0;i<=4;i++)h.ui.last().sprites.add(sprite("caption-"+i,2));
        h.ui.button(new int[]{10,20,30,40},":y");h.ui.button(new int[]{40,20,60,40},":n");
        h.command("ui.panel",new int[]{2},new byte[0]);
        Dc3Ui.Panel caller=h.ui.current;
        h.ui.saveGrid=true;h.command("dd.grid.rect",new int[]{0,0,120,100},new byte[0]);
        h.ui.actions[1]="retgotomenu";h.ui.actions[15]="scroll";
        for(int kind:new int[]{4,0}){
            h.state.write(93,kind,0);
            h.ui.actions[0]=kind==4?"menutitle":"menuend";
            h.command("dd.grid.wait",new int[0],new byte[0]);
            h.command("ui.confirm_position",new int[]{0,0,0,kind},new byte[0]);
            h.command("ui.confirm",new int[0],new byte[0]);
            int slot=h.read(99,254);
            check(h.ui.waiting&&h.ui.gridWaiting&&h.ui.underlay==caller,"PH confirmation keeps the grid for display");
            check(h.menuActionForGrid(0)==null&&h.read(99,254)==slot&&h.ui.waiting,"Underlying slot cannot release PH confirmation or change the slot");
            check(h.menuAction(h.waitTicket(),-15)==null,"Underlying scroll action cannot release PH confirmation");
            check(new String(h.menuAction(h.waitTicket(),0),Binary.SJIS).equals(h.ui.actions[0]),"Yes dispatches the original PH action");
            check(new String(h.menuAction(h.waitTicket(),-1),Binary.SJIS).equals("retgotomenu"),"Back dispatches the original cancel action");
            h.acceptMenuAction(-1);
            check(h.ui.current==caller&&h.ui.underlay==null&&h.ui.activeConfirmation<0,"Cancel releases the modal and restores the grid panel");
        }
        h.command("dd.grid.wait",new int[0],new byte[0]);
        check(new String(h.menuActionForGrid(0),Binary.SJIS).equals("selsave"),"Regular save slot actions work again after cancel");
    }
    public static int run()throws Exception{
        checks=0;Dc4Host h=new Dc4Host(null,TextCodec.identity(),true);h.attach(new Variables(h,Variables.Model.BYTE_WRAP));h.ui.exactCheckboxFlags(false);Dc4UiCommands ui=new Dc4UiCommands();
        Dc3Ui.Panel normal=new Dc3Ui.Panel(),notice=new Dc3Ui.Panel();h.ui.templates[12]=normal;h.ui.templates[21]=notice;h.ui.current=notice;
        ui.command(h,"host.command_with_string",new int[]{0,0,100,40},new byte[0]);h.ui.last().sprites.add(sprite("notice-back",99));h.ui.last().sprites.add(sprite("notice-caption",2));
        ui.command(h,"host.command_with_string",new int[]{10,20,110,60},new byte[]{':','y'});h.ui.last().sprites.add(sprite("notice-ok",99));
        Dc3Ui.Panel caller=new Dc3Ui.Panel();h.ui.current=caller;h.ui.confirmKind=0;h.ui.confirmX=20;h.ui.confirmY=30;h.state.write(93,0,1);
        ui.command(h,"ph.ui.notice",new int[0],new byte[0]);
        check(h.ui.waiting&&h.ui.underlay==caller&&h.ui.activeConfirmation==0,"5B opens notice even when the corresponding93 confirmation flag is set");
        check(h.ui.current.quads.size()==2&&h.ui.current.quads.get(0).resource.equals("notice-back")&&h.ui.current.quads.get(1).resource.equals("notice-caption"),"5B uses template21's backdrop and indexed caption");
        check(h.ui.templates[12]==normal&&h.ui.templates[21]==notice,"Temporary notice construction preserves both original templates");
        check(h.ui.current.buttons.size()==1&&h.ui.current.buttons.get(0).left==30&&h.ui.current.buttons.get(0).top==50,"Notice keeps action bytes and applies native requested origin");
        h.ui.closeConfirmation();h.ui.waiting=false;h.ui.confirmKind=5;
        try{ui.command(h,"ph.ui.notice",new int[0],new byte[0]);throw new AssertionError("Missing caption accepted");}catch(IOException expected){check(h.ui.templates[12]==normal,"Failed construction also restores normal59 template in finally");}
        gridConfirmation();
        return checks;
    }
    public static void main(String[] args)throws Exception{System.out.println("Dc4NoticeTests "+run()+" PASS");}
}
