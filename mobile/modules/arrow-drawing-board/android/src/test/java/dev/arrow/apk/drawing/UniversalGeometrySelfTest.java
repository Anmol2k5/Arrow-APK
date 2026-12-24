package dev.arrow.apk.drawing;

import java.util.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;

public final class UniversalGeometrySelfTest {
    static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static String node(String id,String shape,String parent,boolean visible,int x){
       return "{\"id\":\""+id+"\",\"name\":\""+id+"\",\"position\":["+x+",0,0],\"rotation\":[0,0,0],\"scale\":[3,2,1],"+
           "\"shape\":\""+shape+"\",\"color\":\"#2EB848\",\"opacity\":0.65,\"visible\":"+visible+(parent==null?"":",\"parentId\":\""+parent+"\"")+"}";
    }
    static String scene(String... ns){return "{\"version\":1,\"id\":\"model\",\"title\":\"Test\",\"nodes\":["+String.join(",",ns)+"]}";}
    static void reject(String s){try{UniversalGlb.encode(s,1);throw new AssertionError("Should reject scene");}catch(IllegalArgumentException expected){}}
    static JSONObject json(byte[] glb)throws Exception{
        ByteBuffer b=ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN);
        require(b.getInt()==0x46546c67&&b.getInt()==2&&b.getInt()==glb.length,"GLB header");int n=b.getInt();require(b.getInt()==0x4e4f534a&&n%4==0,"JSON chunk");
        return new JSONObject(new String(glb,20,n,StandardCharsets.UTF_8));
    }
    public static void main(String[] args)throws Exception{
        int primitiveProfiles=0,triangles=0;
        for(String shape:UniversalGeometry.SHAPES)for(int quality=0;quality<=2;quality++){
            UniversalGeometry.Mesh m=UniversalGeometry.mesh(shape,quality);
            require(m==UniversalGeometry.mesh(shape,quality),"cache hit");
            int nv=m.positions.length/3;require(nv>0&&nv<=8192&&m.normals.length==3*nv&&m.uv.length==2*nv&&m.indices.length%3==0,"streams");
            for(int i=0;i<nv;i++){double len=0;for(int k=0;k<3;k++){
                float p=m.positions[3*i+k],n=m.normals[3*i+k];require(Float.isFinite(p)&&Math.abs(p)<=.50001f,"bound "+shape);
                len+=n*n;}require(Math.abs(len-1)<1e-5,"unit normal "+shape);}
            for(float u:m.uv)require(Float.isFinite(u)&&u>=0&&u<=1,"UV");
            for(int i=0;i<m.indices.length;i+=3){
                int a=m.indices[i]&65535,b=m.indices[i+1]&65535,c=m.indices[i+2]&65535;
                require(a<nv&&b<nv&&c<nv,"index");double[] v=new double[3],w=new double[3],n=new double[3];
                for(int j=0;j<3;j++){v[j]=m.positions[b*3+j]-m.positions[a*3+j];w[j]=m.positions[c*3+j]-m.positions[a*3+j];
                    n[j]=m.normals[a*3+j]+m.normals[b*3+j]+m.normals[c*3+j];}
                double x=v[1]*w[2]-v[2]*w[1],y=v[2]*w[0]-v[0]*w[2],z=v[0]*w[1]-v[1]*w[0];
                require(x*x+y*y+z*z>1e-20,"nondegenerate "+shape);
                require(x*n[0]+y*n[1]+z*n[2]>0,"outward "+shape+" "+i);
            }primitiveProfiles++;triangles+=m.indices.length/3;
        }
        for(String kind:new String[]{"cutSphere","cutCylinder","cutBox"}){
            UniversalGeometry.Mesh cut=UniversalGeometry.mesh(kind,1);boolean xFace=false,zFace=false;
            for(int j=0;j<cut.indices.length;j+=3){float[] centroid=new float[3],normal=new float[3];
                for(int v=0;v<3;v++){int at=(cut.indices[j+v]&65535)*3;
                    for(int t=0;t<3;t++){centroid[t]+=cut.positions[at+t]/3;normal[t]+=cut.normals[at+t]/3;}}
                require(centroid[0]<=1e-5||centroid[2]<=1e-5,"material inside removed quadrant "+kind);
                xFace|=Math.abs(centroid[0])<1e-5&&centroid[2]>.05&&normal[0]>.999;
                zFace|=Math.abs(centroid[2])<1e-5&&centroid[0]>.05&&normal[2]>.999;
            }
            require(xFace&&zFace,"missing closed section faces for "+kind);
        }
        UniversalGeometry.Mesh tire=UniversalGeometry.mesh("tire",1);
        for(int i=0;i<tire.positions.length;i+=3)require(Math.hypot(tire.positions[i],tire.positions[i+2])>=.299,"tire bore");
        for(int k:new int[]{1,4,8,23,64,199,200})for(int lod=0;lod<=2;lod++){
            UniversalGeometry.Mesh coil=UniversalGeometry.mesh("spring",lod,k);int nv=coil.positions.length/3;
            require(nv<=8192&&coil==UniversalGeometry.mesh("spring",lod,k),"bounded coil cache");
            // The swept tube emits longitudinal rings at v=0; count crossings of the back plane
            // on those centerline-adjacent samples before the tube wraps its cross-section.
            int cross=0;float last=coil.positions[2];
            for(int i=1;i<nv&&coil.uv[2*i+1]==0;i++){float z=coil.positions[3*i+2];
                if(last<=1e-5&&z>1e-5)cross++;last=z;}
            require(cross==k,"wrong number of turns: "+k+" counted "+cross);
        }
        require(UniversalGeometry.cacheBytes()<=3*1024*1024,"memory budget");UniversalGeometry.clearCache();require(UniversalGeometry.cacheBytes()==0,"release");
        String a=node("body","box",null,true,0),b=node("wing","airfoil","body",true,2),c=node("wing2","airfoil","body",true,-2);
        String spin=b.replace("\"visible\":true","\"visible\":true,\"spin\":[0,120,0]");
        byte[] bytes=UniversalGlb.encodeForExport(scene(a,spin,c),1);JSONObject glb=json(bytes);
        require(glb.getJSONArray("nodes").length()==6&&glb.getJSONArray("meshes").length()==2,"mesh sharing / semantic hierarchy");
        JSONArray nodes=glb.getJSONArray("nodes");require(!nodes.getJSONObject(0).has("scale")&&nodes.getJSONObject(3).getJSONArray("scale").length()==3,"parent units");
        require(nodes.getJSONObject(4).getString("name").equals("#mesh:wing"),"picking ID");require(glb.getJSONArray("materials").getJSONObject(0).getString("alphaMode").equals("BLEND"),"alpha");
        require(glb.getJSONArray("accessors").length()==10&&glb.getJSONArray("animations").length()==1,"spin clip");
        require(!json(UniversalGlb.encode(scene(a,spin,c),1)).has("animations"),"playback driver owns clock");
        require(!json(UniversalGlb.encode(scene(a.replace("true","false"),b,c),1)).has("meshes"),"hidden subtree");
        String paint=a.replace("\"visible\":true","\"visible\":true,\"finish\":\"paint\""),
          rubber=a.replace("\"visible\":true","\"visible\":true,\"finish\":\"rubber\"").replace("\"id\":\"body\"","\"id\":\"wheel\"");
        JSONArray pbr=json(UniversalGlb.encode(scene(paint,rubber),1)).getJSONArray("materials");require(pbr.length()==2,"same color different finish");
        require(pbr.getJSONObject(1).getJSONObject("pbrMetallicRoughness").getDouble("roughnessFactor")>.85,"rubber is rough");
        reject(scene(paint.replace("\"paint\"","\"https://shader.invalid\"")));
        String lathe=a.replace("\"shape\":\"box\"","\"shape\":\"lathe\",\"profile\":[[0.24,-0.5],[0.40,-0.1],[0.1,0.5]]"),
               variant=lathe.replace("0.24","0.14").replace("\"id\":\"body\"","\"id\":\"variant\"");
        JSONObject profiles=json(UniversalGlb.encodeForExport(scene(lathe,variant),1));
        require(profiles.getJSONArray("meshes").length()==2,"distinct profiles must not share a mesh");
        reject(scene(lathe.replace("[0.40,-0.1]","[0.40,0.5]")));reject(scene(lathe.replace("0.24","0.51")));
        reject(scene(lathe.replace("\"shape\":\"lathe\"","\"shape\":\"box\"")));reject(scene(a.replace("\"box\"","\"extrusion\"")));
        String cross=a.replace("\"shape\":\"box\"","\"shape\":\"extrusion\",\"profile\":[[0,0],[0.4,0.4],[0.4,0],[0,0.4]]");
        reject(scene(cross));
        String grouped=scene(a,b).replace("\"nodes\":","\"groups\":[{\"id\":\"frameGroup\",\"name\":\"Frame\",\"members\":[\"body\",\"wing\"]}],\"lockedIds\":[\"body\"],\"nodes\":");
        require(json(UniversalGlb.encodeForExport(grouped,1)).getJSONArray("nodes").length()==4,"editor metadata preserves mesh construction");
        reject(grouped.replace("\"body\",\"wing\"","\"body\",\"body\""));reject(grouped.replace("\"lockedIds\":[\"body\"]","\"lockedIds\":[\"missing\"]"));
        reject(scene(a,a));reject(scene(node("a","box","b",true,0),node("b","box","a",true,0)));
        reject(scene(node("a","box","unused",true,0)));reject(scene(a.replace("\"box\"","\"superMesh\"")));
        reject(scene(a.replace("\"opacity\":0.65","\"opacity\":true")));reject(scene(a.replace("[3,2,1]","[3,-2,1]")));
        reject(scene(a.replace("\"name\":","\"url\":\"https://invalid.example/\",\"name\":")));
        reject(scene(a).replace("1,\"id","\"1\",\"id"));reject("[[[[[[[[[[".repeat(1000));
        if(args.length>0)Files.write(Path.of(args[0]),bytes);
        System.out.println("PASS "+primitiveProfiles+" procedural profiles, "+triangles+" indexed triangles, outward normals, UV, bounds, cache, GLB grouping, reusable accessors, visibility, animation export and rejection tests");
    }
}
