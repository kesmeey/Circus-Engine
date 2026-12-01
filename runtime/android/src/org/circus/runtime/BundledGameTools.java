package org.circus.runtime;

import android.app.*;
import android.content.*;
import android.os.Handler;
import java.io.*;
import org.circus.core.*;

/** Title screen actions for the bundled game. */
final class BundledGameTools {
    static final int PICK_PROGRESS=8101;
    private final RuntimeActivity activity;private final Handler main=new Handler();private boolean picking;
    BundledGameTools(RuntimeActivity activity){this.activity=activity;}
    void show(){
        if(activity.engine==null||activity.failed||activity.closed||activity.toolsPaused||activity.isFinishing())return;
        activity.pauseTools();
        new AlertDialog.Builder(activity).setTitle("D.C.4 Plus Harmony")
                .setItems(new String[]{"导入原版 system.dat","退出游戏"},(dialog,which)->{
                    if(which==0)pickProgress();else activity.finish();
                }).setNegativeButton("返回标题",null)
                .setOnDismissListener(d->{if(!picking)activity.resumeTools();}).show();
    }
    private void pickProgress(){
        picking=true;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{activity.startActivityForResult(intent,PICK_PROGRESS);}
        catch(Exception e){picking=false;message("无法选择存档",e.toString());}
    }
    void result(int request,int result,Intent data){if(request!=PICK_PROGRESS)return;picking=false;if(result!=Activity.RESULT_OK||data==null||data.getData()==null){activity.resumeTools();return;}activity.pauseTools();activity.submit(()->{try{DesktopEngine engine=activity.engine;if(engine==null)throw new IOException("游戏尚未启动");engine.persist();NativeSaveImport.Preview preview=NativeSaveImport.prepareFile(engine.resources,engine.codec,new File(activity.getFilesDir(),"shared-saves").toPath(),SelectedSaveFile.open(activity.getContentResolver(),data.getData()));main.post(()->preview(preview));}catch(Exception e){main.post(()->message("未导入所选文件",e.getMessage()));}});}
    private void preview(NativeSaveImport.Preview preview){if(activity.closed)return;if(preview.additions.total==0){message("无需合并进度",preview.description());return;}new AlertDialog.Builder(activity).setTitle("导入原版进度").setMessage(preview.description()+"\n\n导入后返回标题，已有剧情存档保留。").setPositiveButton("导入",(d,w)->apply(preview)).setNegativeButton("取消",(d,w)->activity.resumeTools()).setOnCancelListener(d->activity.resumeTools()).show();}
    private void apply(NativeSaveImport.Preview preview){activity.submit(()->{boolean committed=false;try{NativeSaveImport.Result result=NativeSaveImport.apply(preview);committed=true;activity.restartAfterProgress();main.post(()->message("导入完成",result.description()));}catch(Exception e){if(committed){activity.engine=null;main.post(()->{if(!activity.closed)new AlertDialog.Builder(activity).setTitle("进度已导入").setMessage("重新启动游戏后生效。\n"+e.getMessage()).setPositiveButton("关闭游戏",(d,w)->activity.finish()).setCancelable(false).show();});}else main.post(()->message("未完成导入",e.getMessage()));}});}
    private void message(String title,String text){if(activity.closed)return;new AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("确定",(d,w)->activity.resumeTools()).setOnCancelListener(d->activity.resumeTools()).show();}
}
