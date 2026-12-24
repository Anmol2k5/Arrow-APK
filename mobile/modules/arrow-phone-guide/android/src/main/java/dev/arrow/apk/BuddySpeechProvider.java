package dev.arrow.apk;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.speech.RecognitionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Optional alternative for a user-triggered utterance. Never silently change providers. */
final class BuddySpeechProvider {
    static List<ComponentName> choices(Context context){
        List<ComponentName> out=new ArrayList<>();
        try{
            for(ResolveInfo item:context.getPackageManager().queryIntentServices(
                    new Intent(RecognitionService.SERVICE_INTERFACE),0)){
                ServiceInfo s=item.serviceInfo;
                if(s==null||!s.enabled||!s.exported||s.applicationInfo==null||!s.applicationInfo.enabled||
                   !"android.permission.BIND_SPEECH_RECOGNITION_SERVICE".equals(s.permission)||
                   (s.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)continue;
                ComponentName key=new ComponentName(s.packageName,s.name);
                if(!out.contains(key))out.add(key);
            }
        }catch(RuntimeException ignored){out.clear();}
        out.sort(Comparator.comparing((ComponentName value)->value.flattenToShortString()));
        return out;
    }
    static boolean available(Context context,ComponentName key){return key!=null&&choices(context).contains(key);}
    private BuddySpeechProvider(){}
}
