package dev.arrow.apk.drawing;


import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Built off the UI thread. GLB encoder validates before any native engine sees its bytes. */
final class UniversalPrepared {
    static final class Node {
        final String id,shape,parent;
        final float[] p,r,s,spin, local=new float[16], world=new float[16];
        final double[][] profile; final int color,turns; final float opacity;
        final boolean visible,animated;
        final float[] dp=new float[3],dr=new float[3];
        boolean shown,branchVisible,localCached;
        int parentIndex=-1;
        Node(JSONObject n,String sceneId)throws Exception {
            id=n.getString("id");shape=n.getString("shape");parent=n.optString("parentId","");
            p=vec(n,"position",0);r=vec(n,"rotation",0);s=vec(n,"scale",1);spin=vec(n,"spin",0);
            profile=UniversalGlb.readProfile(n,shape);turns=n.optInt("turns",5);visible=n.getBoolean("visible");opacity=(float)n.getDouble("opacity");color=(0xff000000 | Integer.parseInt(n.getString("color").substring(1),16));
            animated=UniversalMotion.applies(sceneId,id)||spin[0]!=0||spin[1]!=0||spin[2]!=0;
        }
        private static float[] vec(JSONObject n,String key,float def)throws Exception{
            JSONArray a=n.optJSONArray(key);if(a==null)return new float[]{def,def,def};
            return new float[]{(float)a.getDouble(0),(float)a.getDouble(1),(float)a.getDouble(2)};
        }
        void transform(String sceneId,double t) {
            if(!animated&&localCached)return;localCached=true;
            java.util.Arrays.fill(dp,0);java.util.Arrays.fill(dr,0);
            UniversalMotion.pose(sceneId,id,t,dp,dr);
            UniversalMatrices.model(local,p[0]+dp[0],p[1]+dp[1],p[2]+dp[2],
                (r[0]+dr[0]+spin[0]*t)%360,(r[1]+dr[1]+spin[1]*t)%360,(r[2]+dr[2]+spin[2]*t)%360);
        }
    }
    final String id;
    final byte[] glb;
    final Node[] nodes;
    final LinkedHashMap<String,Node> byId=new LinkedHashMap<>();
    final boolean hasAnimation,mayInstance;
    final float[] center=new float[3];
    float radius;
    final boolean imported;
    boolean measuredImportBounds;
    UniversalPrepared(String assetId,byte[] vettedGlb) {
        id=assetId;glb=vettedGlb;nodes=new Node[0];hasAnimation=false;mayInstance=false;radius=1;imported=true;
    }
    UniversalPrepared(String json,int quality) throws Exception {
        if(json==null||json.length()>512_000)throw new IllegalArgumentException("scene size");
        UniversalGlb.guardJson(json,512_000);
        JSONObject root=new JSONObject(json); id=root.getString("id");JSONArray raw=root.getJSONArray("nodes");
        if(raw.length()<1||raw.length()>(quality==0?96:quality==1?256:512))throw new IllegalArgumentException("node budget");
        imported=false;glb=UniversalGlb.encode(json,quality);
        for(int i=0;i<raw.length();i++){
            Node n=new Node(raw.getJSONObject(i),id); if(byId.put(n.id,n)!=null)throw new IllegalArgumentException("duplicate");
        }
        ArrayList<Node> sorted=new ArrayList<>();
        java.util.HashMap<String,Integer> positions=new java.util.HashMap<>();
        while(sorted.size()<byId.size()){
            int before=sorted.size(); for(Node n:byId.values()){
                if(positions.containsKey(n.id))continue;
                if(!n.parent.isEmpty()){Integer parent=positions.get(n.parent);if(parent==null)continue;n.parentIndex=parent;}
                positions.put(n.id,sorted.size());sorted.add(n);
            }
            if(before==sorted.size())throw new IllegalArgumentException("parent");
        }
        nodes=sorted.toArray(new Node[0]);boolean motion=false;
        float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
        evaluate(0);boolean seen=false,repeated=false;
        java.util.HashSet<String> primitives=new java.util.HashSet<>();
        for(Node n:nodes){
            motion|=n.branchVisible&&n.animated; if(!n.shown)continue; seen=true;
            // A cheap hint: Filament does the authoritative geometry/material identity check.
            if(n.opacity==1 && !primitives.add(n.shape+":"+n.turns+":"+n.color))repeated=true;
            for(int j=0;j<3;j++){
                float extent=(Math.abs(n.world[j])*n.s[0]+Math.abs(n.world[4+j])*n.s[1]+Math.abs(n.world[8+j])*n.s[2])*.5f;
                float c=n.world[12+j];lo[j]=Math.min(lo[j],c-extent);hi[j]=Math.max(hi[j],c+extent);
            }
        }
        hasAnimation=motion;mayInstance=repeated;float sum=0;
        if(seen)for(int j=0;j<3;j++){center[j]=(lo[j]+hi[j])*.5f;float d=(hi[j]-lo[j])*.5f;sum+=d*d;}
        radius=Math.max(.001f,(float)Math.sqrt(sum));
    }
    /** Frame the selected native hierarchy, not just the anchor's own mesh. A
     * fully transparent joint may own visible geometry at a substantial offset.
     * Explicit visibility, in contrast, hides the entire branch. Use current
     * evaluated transforms and per-mesh dimensions (Arrow does not inherit mesh
     * scale into child translations). Called on explicit focus, not every frame. */
    boolean frameComponent(UniversalOrbit camera,String id,boolean smooth) {
        Node target=byId.get(id);
        if(target==null || !target.branchVisible)return false;
        boolean[] member=new boolean[nodes.length];boolean seen=false;
        double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY};
        double[] hi={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
        for(int i=0;i<nodes.length;i++){
            Node n=nodes[i];member[i]=n==target || (n.parentIndex>=0 && member[n.parentIndex]);
            if(!member[i] || !n.shown)continue;
            seen=true;
            for(int j=0;j<3;j++){
                double e=(Math.abs(n.world[j])*n.s[0]+Math.abs(n.world[4+j])*n.s[1]+Math.abs(n.world[8+j])*n.s[2])*.5;
                double c=n.world[12+j];lo[j]=Math.min(lo[j],c-e);hi[j]=Math.max(hi[j],c+e);
            }
        }
        if(!seen)return false;
        double r=Math.hypot(Math.hypot(hi[0]-lo[0],hi[1]-lo[1]),hi[2]-lo[2])*.65;
        camera.frame((lo[0]+hi[0])*.5,(lo[1]+hi[1])*.5,(lo[2]+hi[2])*.5,Math.max(radius*.045,r),smooth);
        return true;
    }
    private double evaluated=Double.NaN;
    void evaluate(double time){
        // Camera-only changes and paused motion never require recomputing hierarchy.
        if(evaluated==time)return;evaluated=time;
        for(Node n:nodes){
            n.transform(id,time);n.branchVisible=n.visible;
            if(n.parentIndex<0)System.arraycopy(n.local,0,n.world,0,16);
            else {Node parent=nodes[n.parentIndex];n.branchVisible &= parent.branchVisible;UniversalMatrices.multiply(n.world,parent.world,n.local);}
            n.shown=n.branchVisible&&n.opacity>0;
        }
    }
}
