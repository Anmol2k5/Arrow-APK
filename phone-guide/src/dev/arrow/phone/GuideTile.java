package dev.arrow.phone;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
public final class GuideTile extends TileService {
 @Override public void onStartListening() { super.onStartListening(); Tile t=getQsTile(); if(t!=null){t.setState(Tile.STATE_INACTIVE);t.setSubtitle("Open phone guide");t.updateTile();} }
 @Override public void onClick() {
  super.onClick();
  Runnable open=()->{
    Intent i=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    if(Build.VERSION.SDK_INT>=34) startActivityAndCollapse(PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_IMMUTABLE));
    else startActivityAndCollapse(i);
  };
  if(isLocked()) unlockAndRun(open); else open.run();
 }
}
