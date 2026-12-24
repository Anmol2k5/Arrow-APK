package dev.arrow.ci;

import android.app.Instrumentation;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

/** Only the system Files app on a fresh English-language, empty, name-verified test AVD.
 * No storage permission, no private content enumeration, no screenshot, no replacement clicks. */
final class SceneDocumentsCheck {
    static void saveToDownloads(Instrumentation ins,String suffix) throws Exception {
        if (!("json".equals(suffix)||"glb".equals(suffix)||"png".equals(suffix))) throw new AssertionError("U3D_DOCUMENT_TYPE");
        long end=SystemClock.elapsedRealtime()+22000;
        boolean drawer=false,selected=false;
        while(SystemClock.elapsedRealtime()<end){
            AccessibilityNodeInfo root=ins.getUiAutomation().getRootInActiveWindow();
            String pkg=root==null?"":String.valueOf(root.getPackageName());
            if(!"com.android.documentsui".equals(pkg)&&!"com.google.android.documentsui".equals(pkg)){SystemClock.sleep(150);continue;}
            PackageManager pm=ins.getTargetContext().getPackageManager();
            if((pm.getApplicationInfo(pkg,0).flags & ApplicationInfo.FLAG_SYSTEM)==0)throw new AssertionError("U3D_DOCUMENT_AUTHORITY");
            // Restrict action to Downloads. The title is in toolbar/breadcrumb when the drawer is closed.
            AccessibilityNodeInfo downloads=word(root,"Downloads");
            if(drawer&&!selected&&click(downloads)){selected=true;SystemClock.sleep(600);continue;}
            AccessibilityNodeInfo field=first(root,pkg+":id/title");
            if(field==null||!field.isEditable())field=first(root,"android:id/title");
            if(field==null||!field.isEditable())field=edit(root,0);
            if(downloads!=null && (!drawer||selected) && field!=null){
                String name=String.valueOf(field.getText());
                if(!("Arrow-scene."+suffix).equals(name)&&!"Arrow-scene".equals(name))throw new AssertionError("U3D_DOCUMENT_NAME");
                AccessibilityNodeInfo save=first(root,pkg+":id/button_create");
                if(save==null)save=word(root,"SAVE");
                if(save==null)save=word(root,"Save");
                if(click(save))return;
            }
            if(!drawer&&downloads==null&&field!=null){
                AccessibilityNodeInfo roots=word(root,"Show roots");
                if(roots==null)roots=word(root,"Show navigation drawer");
                if(click(roots)){drawer=true;SystemClock.sleep(350);}
            }
            SystemClock.sleep(150);
        }
        throw new AssertionError("U3D_DOCUMENT_PICKER_NOT_READY");
    }
    private static AccessibilityNodeInfo first(AccessibilityNodeInfo root,String id){
        List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByViewId(id);
        if(nodes!=null)for(AccessibilityNodeInfo n:nodes)if(n!=null&&n.isVisibleToUser())return n;
        return null;
    }
    private static AccessibilityNodeInfo edit(AccessibilityNodeInfo n,int depth){
        if(n==null||depth>30)return null;
        if(n.isEditable()&&n.isVisibleToUser())return n;
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo a=edit(n.getChild(i),depth+1);if(a!=null)return a;}
        return null;
    }
    private static AccessibilityNodeInfo word(AccessibilityNodeInfo n,String exact){
        return word(n,exact,0);
    }
    private static AccessibilityNodeInfo word(AccessibilityNodeInfo n,String exact,int depth){
        if(n==null||depth>30)return null;
        if(n.isVisibleToUser()&&(exact.contentEquals(String.valueOf(n.getText()))||exact.contentEquals(String.valueOf(n.getContentDescription()))))return n;
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo child=word(n.getChild(i),exact,depth+1);if(child!=null)return child;}
        return null;
    }
    private static boolean click(AccessibilityNodeInfo n){
        for(int i=0;n!=null&&i<5;i++,n=n.getParent())
            if(n.isVisibleToUser()&&n.isEnabled()&&n.isClickable()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;
        return false;
    }
    private SceneDocumentsCheck(){}
}
