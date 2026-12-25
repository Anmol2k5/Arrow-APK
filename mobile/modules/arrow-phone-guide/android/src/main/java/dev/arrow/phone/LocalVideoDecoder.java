package dev.arrow.phone;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.OsConstants;

final class LocalVideoDecoder {
 static boolean localDocument(Context ctx,Uri uri) {
    if(uri==null||!"content".equals(uri.getScheme())||uri.getQuery()!=null||uri.getFragment()!=null)return false;
    String a=uri.getAuthority(),pkg="com.android.externalstorage.documents".equals(a)?"com.android.externalstorage":
       "com.android.providers.downloads.documents".equals(a)?"com.android.providers.downloads":null;
    if(pkg==null)return false;
    var p=ctx.getPackageManager().resolveContentProvider(a,0);
    return p!=null&&pkg.equals(p.packageName)&&p.applicationInfo!=null&&
      (p.applicationInfo.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0&&DocumentsContract.isDocumentUri(ctx,uri);
 }
 static Bitmap read(Context ctx,Uri uri,long target) throws Exception {
    if(Build.VERSION.SDK_INT<27||target<0||!localDocument(ctx,uri))throw new IllegalArgumentException();
    var cr=ctx.getContentResolver();
    String mime=cr.getType(uri);
    if(!"video/mp4".equals(mime)&&!"video/webm".equals(mime))throw new IllegalArgumentException();
    try(var fd=cr.openFileDescriptor(uri,"r")) {
      if(fd==null)throw new IllegalArgumentException();
      var stat=Os.fstat(fd.getFileDescriptor());
      if(!OsConstants.S_ISREG(stat.st_mode)||stat.st_size<1||stat.st_size>VideoFrameRules.MAX_BYTES)throw new IllegalArgumentException();
      MediaExtractor stream=new MediaExtractor();
      try{
        stream.setDataSource(fd.getFileDescriptor(),0,stat.st_size);
        var pssh=stream.getPsshInfo();var drm=stream.getDrmInitData();
        if((drm!=null&&(Build.VERSION.SDK_INT<30||drm.getSchemeInitDataCount()!=0))||(pssh!=null&&!pssh.isEmpty())||stream.getTrackCount()>16)throw new IllegalArgumentException();
        int video=0;
        for(int i=0;i<stream.getTrackCount();i++){
          MediaFormat f=stream.getTrackFormat(i);
          if(f.containsKey("crypto-mode")||f.containsKey("crypto-key")||f.containsKey("ca-system-id"))throw new IllegalArgumentException();
          String m=f.getString(MediaFormat.KEY_MIME);
          if(m!=null&&m.startsWith("video/"))video++;
        }
        if(video!=1)throw new IllegalArgumentException();
      }finally{stream.release();}
      MediaMetadataRetriever r=new MediaMetadataRetriever();
      try{
        r.setDataSource(fd.getFileDescriptor(),0,stat.st_size);
        int w=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
        int h=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
        String angle=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        long duration=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        int[] size=VideoFrameRules.size(w,h,angle==null?0:Integer.parseInt(angle),duration,target);
        Bitmap bitmap=r.getScaledFrameAtTime(target*1000,MediaMetadataRetriever.OPTION_CLOSEST,size[0],size[1]);
        if(bitmap==null)throw new IllegalArgumentException();
        if(bitmap.getWidth()>VideoFrameRules.MAX_PREVIEW||bitmap.getHeight()>VideoFrameRules.MAX_PREVIEW){
          bitmap.recycle();throw new IllegalArgumentException();
        }
        return bitmap; // No presentation timestamp is supplied by MediaMetadataRetriever. Never assert exact PTS.
      }finally{r.release();}
    }
 }
 private LocalVideoDecoder(){}
}
