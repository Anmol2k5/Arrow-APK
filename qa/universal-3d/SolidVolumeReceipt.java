package dev.arrow.apk.drawing;
import java.nio.file.*;
import org.json.*;
/** Independent signed-tetrahedral integration over actual native triangle buffers.
 * Curved meshes approximate the ideal solid; planar extrusions are exact apart
 * from float precision. No Android/GPU claims. */
final class SolidVolumeReceipt{
 public static void main(String[] args)throws Exception{
  var cases=new JSONArray(Files.readString(Path.of(args[0],"solid-measures.json")));var report=new JSONArray();
  for(int i=0;i<cases.length();i++){
   var row=cases.getJSONObject(i);var shape=row.getString("shape");var p=row.optJSONArray("profile");double[][] profile=null;
   if(p!=null){profile=new double[p.length()][2];for(int j=0;j<p.length();j++){var pt=p.getJSONArray(j);profile[j][0]=pt.getDouble(0);profile[j][1]=pt.getDouble(1);}}
   var scale=row.getJSONArray("scale");var mesh=UniversalGeometry.mesh(shape,2,5,profile);double sum=0;
   for(int j=0;j<mesh.indices.length;j+=3){
    int a=(mesh.indices[j]&65535)*3,b=(mesh.indices[j+1]&65535)*3,c=(mesh.indices[j+2]&65535)*3;
    float[] t=mesh.positions;double ax=t[a],ay=t[a+1],az=t[a+2],bx=t[b],by=t[b+1],bz=t[b+2],cx=t[c],cy=t[c+1],cz=t[c+2];
    sum+=ax*(by*cz-bz*cy)+ay*(bz*cx-bx*cz)+az*(bx*cy-by*cx);
   }
   double actual=Math.abs(sum)*scale.getDouble(0)*scale.getDouble(1)*scale.getDouble(2)/6;
   double ideal=row.getDouble("volume"),relative=Math.abs(actual/ideal-1);
   boolean planar=java.util.Set.of("box","cutBox","pyramid","gable","extrusion").contains(shape);
   if(!Double.isFinite(relative)||relative>(planar?0.00001:0.015))throw new AssertionError(shape+" mesh/analytic disagreement "+relative);
   report.put(new JSONObject().put("shape",shape).put("nativeMeshVolume",actual).put("ideal",ideal).put("fractionalDifference",relative));
  }
  var result=new JSONObject().put("scope","LOD2 production mesh, local unit volume; not a physical measurement.").put("results",report);
  Files.writeString(Path.of(args[1],"solid-volume-receipt.json"),result.toString(2));System.out.println("Verified analytic teaching volumes against "+report.length()+" real native meshes.");
 }
}
