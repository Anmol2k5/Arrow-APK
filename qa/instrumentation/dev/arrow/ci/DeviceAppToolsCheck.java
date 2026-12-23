package dev.arrow.ci;

import android.app.Activity;
import android.app.Instrumentation;
import android.accessibilityservice.AccessibilityService;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Installed-target test of production Kotlin classes. Uses real PackageManager and native dialog,
 * and verifies a real application transition to the separately installed synthetic calculator.
 * No testing interface or fixture-specific target is embedded in the product. */
public final class DeviceAppToolsCheck {
    static final String FIXTURE="dev.arrow.practice.calculator";
    private static final String PREFIX="dev.arrow.apk.";
    private DeviceAppToolsCheck() {}
    interface Fn { Object invoke(Object[] values); }
    static Object fn(ClassLoader loader,String name,Fn f) throws Exception {
        Class<?> t=loader.loadClass("kotlin.jvm.functions."+name);
        return Proxy.newProxyInstance(loader,new Class<?>[]{t},new InvocationHandler(){public Object invoke(Object p,Method m,Object[] a){
            if ("invoke".equals(m.getName())) return f.invoke(a);
            if ("hashCode".equals(m.getName())) return System.identityHashCode(p);
            if ("equals".equals(m.getName())) return p==a[0];
            return "fixture callback";
        }});
    }
    @SuppressWarnings({"unchecked","rawtypes"})
    static Object request(ClassLoader l,String token,String id,String pkg,Map<String,String> args) throws Exception {
        Class<?> req=l.loadClass(PREFIX+"DeviceActionRequest"), type=l.loadClass(PREFIX+"DeviceActionType");
        for(Constructor<?> c:req.getConstructors()) if(c.getParameterTypes().length==10)
            return c.newInstance(1,token,id,null,pkg,Enum.valueOf((Class)type,"OPEN_APP"),null,args,null,5000L);
        throw new AssertionError("Unexpected request constructor");
    }
    static AccessibilityNodeInfo button(AccessibilityNodeInfo n,String text,int depth){
        if(n==null || depth>12)return null;
        if (text.contentEquals(n.getText()==null?"":n.getText()) && n.isClickable()) return n;
        for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo x=button(n.getChild(i),text,depth+1); if(x!=null)return x;}
        return null;
    }
    static boolean foreground(Instrumentation i,String pkg) {
        AccessibilityNodeInfo n=i.getUiAutomation().getRootInActiveWindow();
        return n!=null && pkg.contentEquals(n.getPackageName()==null?"":n.getPackageName());
    }
    static void focus(Instrumentation inst,Activity a){
        final AtomicBoolean v=new AtomicBoolean();
        long end=SystemClock.elapsedRealtime()+3500;
        while(SystemClock.elapsedRealtime()<end){
            inst.runOnMainSync(new Runnable(){public void run(){v.set(a.hasWindowFocus());}});
            if(v.get())return;
            SystemClock.sleep(60);
        }
        throw new AssertionError("Arrow foreground review did not regain focus");
    }
    public static void run(Instrumentation inst,Activity arrow) throws Exception {
        focus(inst,arrow);
        final String session="synthetic-native-review";
        ClassLoader l=arrow.getClassLoader();
        Class<?> cls=l.loadClass(PREFIX+"DeviceAppTools"), requestClass=l.loadClass(PREFIX+"DeviceActionRequest");
        Class<?> cb=l.loadClass("kotlin.jvm.functions.Function1");
        AtomicBoolean active=new AtomicBoolean(true);
        Object tools=cls.getConstructors()[0].newInstance(arrow,
            fn(l,"Function0",new Fn(){public Object invoke(Object[] a){return Collections.singleton(FIXTURE);}}),
            fn(l,"Function1",new Fn(){public Object invoke(Object[] a){return active.get() && session.equals(a[0]);}}));
        List<?> hits=(List<?>)cls.getMethod("discover",String.class).invoke(tools,"Arrow Practice Calculator");
        if(hits.size()!=1)throw new AssertionError("Real fixture discovery did not resolve uniquely");
        Object app=hits.get(0); String component=(String)app.getClass().getMethod("getComponent").invoke(app);
        Map<String,String> args=Collections.singletonMap("component",component);
        Object req=request(l,session,"real-launch",FIXTURE,args);
        if(cls.getMethod("prepare",requestClass).invoke(tools,req)==null)throw new AssertionError("Expected preview");
        for(Object rejected:new Object[]{request(l,"expired","x",FIXTURE,args),
                request(l,session,"y",FIXTURE,Collections.singletonMap("component",FIXTURE+"/bad.Target")),
                request(l,session,"z","com.android.settings",Collections.emptyMap())})
            if(cls.getMethod("prepare",requestClass).invoke(tools,rejected)!=null)throw new AssertionError("Unexpected preview");
        final AtomicReference<Object> reply=new AtomicReference<>();
        Object callback=fn(l,"Function1",new Fn(){public Object invoke(Object[] a){reply.set(a[0]);return null;}});
        final AtomicReference<Throwable> thrown=new AtomicReference<>();
        Runnable review=new Runnable(){public void run(){
            try {cls.getMethod("reviewAndLaunch",requestClass,cb).invoke(tools,req,callback);}
            catch(Throwable e){thrown.set(e);}
        }};
        inst.runOnMainSync(review);
        if(thrown.get()!=null)throw new AssertionError(thrown.get());
        if(reply.get()!=null || foreground(inst,FIXTURE))throw new AssertionError("Review missing or prematurely launched");
        inst.runOnMainSync(new Runnable(){public void run(){try{cls.getMethod("cancel").invoke(tools);}catch(Throwable e){thrown.set(e);}}});
        inst.waitForIdleSync();
        assertStatus(reply.get(),"CANCELLED");
        if(foreground(inst,FIXTURE))throw new AssertionError("Cancelled intent launched");
        focus(inst,arrow);
        // Exercise the same standalone handoff entry used by React, not just its lower-level intent builder.
        reply.set(null);
        final Class<?> facade=l.loadClass(PREFIX+"DeviceIntentReview");
        final Object owner=facade.getField("INSTANCE").get(null);
        inst.runOnMainSync(new Runnable(){public void run(){
            try{facade.getMethod("review",Activity.class,String.class,String.class,Map.class,cb)
                .invoke(owner,arrow,"OPEN_APP",FIXTURE,args,callback);}
            catch(Throwable e){thrown.set(e);}
        }});
        if(thrown.get()!=null)throw new AssertionError(thrown.get());
        long deadline=SystemClock.elapsedRealtime()+6000;
        boolean clicked=false;
        while(SystemClock.elapsedRealtime()<deadline){
            AccessibilityNodeInfo n=button(inst.getUiAutomation().getRootInActiveWindow(),"Continue",0);
            if(n!=null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)){clicked=true;break;}
            SystemClock.sleep(80);
        }
        if(!clicked)throw new AssertionError("Native confirmation not rendered");
        while(SystemClock.elapsedRealtime()<deadline && !foreground(inst,FIXTURE))SystemClock.sleep(80);
        if(!foreground(inst,FIXTURE))throw new AssertionError("Wrong foreground after confirmed intent");
        assertStatus(reply.get(),"EXECUTED_UNVERIFIED"); // independent foreground check above
        if(!inst.getUiAutomation().performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
            throw new AssertionError("AVD could not go back from synthetic calculator");
        long beforeHome=SystemClock.elapsedRealtime()+5000;
        while(SystemClock.elapsedRealtime()<beforeHome && !foreground(inst,arrow.getPackageName()))SystemClock.sleep(80);
        if(!foreground(inst,arrow.getPackageName()))throw new AssertionError("Arrow did not resume after fixture");
        inst.waitForIdleSync();
    }
    private static void assertStatus(Object result,String expected)throws Exception{
        if(result==null || !expected.equals(String.valueOf(result.getClass().getMethod("getStatus").invoke(result))))
            throw new AssertionError("Wrong review status: "+expected);
    }
}
