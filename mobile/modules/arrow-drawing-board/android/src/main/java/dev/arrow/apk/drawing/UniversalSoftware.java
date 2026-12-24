package dev.arrow.apk.drawing;

import java.util.Arrays;


/** Independent low-resolution depth-buffer fallback; renders the same indexed geometry, not a preview image. */
final class UniversalSoftware {
    static final int SIZE=224, BG=0xff1e2638;
    final int[] pixels=new int[SIZE*SIZE], hits=new int[SIZE*SIZE];
    final float[] zbuffer=new float[SIZE*SIZE];
    private float[] vertices=new float[0];
    void render(UniversalPrepared model,float[][] clipMatrices) {
        Arrays.fill(pixels,BG);Arrays.fill(hits,-1);Arrays.fill(zbuffer,Float.POSITIVE_INFINITY);
        for(int k=0;k<model.nodes.length;k++){
            if(Thread.currentThread().isInterrupted())return;
            UniversalPrepared.Node n=model.nodes[k];if(!n.shown)continue;
            UniversalGeometry.Mesh mesh=UniversalGeometry.mesh(n.shape,0,n.turns,n.profile);
            float[] m=clipMatrices[k],v=mesh.positions;
            if(vertices.length<v.length) vertices=new float[v.length];
            for(int i=0;i<v.length;i+=3){
                float x=v[i]*n.s[0],y=v[i+1]*n.s[1],z=v[i+2]*n.s[2];
                float w=m[3]*x+m[7]*y+m[11]*z+m[15];
                float ndc=(m[2]*x+m[6]*y+m[10]*z+m[14])/w;
                if(!(w>0&&ndc>=-1&&ndc<=1)){vertices[i]=Float.NaN;continue;}
                vertices[i]=(.5f+.5f*(m[0]*x+m[4]*y+m[8]*z+m[12])/w)*SIZE;
                vertices[i+1]=(.5f-.5f*(m[1]*x+m[5]*y+m[9]*z+m[13])/w)*SIZE;
                vertices[i+2]=ndc;
            }
            for(int i=0;i<mesh.indices.length;i+=3){
                int a=3*(mesh.indices[i]&65535),b=3*(mesh.indices[i+1]&65535),c=3*(mesh.indices[i+2]&65535);
                float ax=vertices[a],ay=vertices[a+1],az=vertices[a+2],ux=vertices[b]-ax,uy=vertices[b+1]-ay,vx=vertices[c]-ax,vy=vertices[c+1]-ay;
                float det=ux*vy-uy*vx;if(!Float.isFinite(det)||Math.abs(det)<.00001f)continue;
                int l=Math.max(0,(int)Math.floor(Math.min(ax,Math.min(vertices[b],vertices[c])))),r=Math.min(SIZE-1,(int)Math.ceil(Math.max(ax,Math.max(vertices[b],vertices[c]))));
                int t=Math.max(0,(int)Math.floor(Math.min(ay,Math.min(vertices[b+1],vertices[c+1])))),bt=Math.min(SIZE-1,(int)Math.ceil(Math.max(ay,Math.max(vertices[b+1],vertices[c+1]))));
                float nx=mesh.normals[a]/n.s[0],ny=mesh.normals[a+1]/n.s[1],nz=mesh.normals[a+2]/n.s[2];
                float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);float[] rot=n.world;
                float illum=.38f+.62f*Math.max(0,((rot[0]*nx+rot[4]*ny+rot[8]*nz)*.45f+(rot[1]*nx+rot[5]*ny+rot[9]*nz)*.75f+(rot[2]*nx+rot[6]*ny+rot[10]*nz)*.48f)/Math.max(.00001f,len));
                int rgb=0xff000000 | ((int)(((n.color>>>16)&255)*illum)<<16) | ((int)(((n.color>>>8)&255)*illum)<<8) | (int)((n.color&255)*illum);
                for(int y=t;y<=bt;y++)for(int x=l;x<=r;x++){
                    float xx=x+.5f-ax,yy=y+.5f-ay,beta=(xx*vy-yy*vx)/det,gamma=(ux*yy-uy*xx)/det;
                    if(beta<0||gamma<0||beta+gamma>1)continue;
                    // Ordered dithering is deterministic and preserves visibility through translucent shells.
                    if(n.opacity<1&&((x*3+y*5)&15)>=n.opacity*16)continue;
                    int idx=y*SIZE+x;float depth=az+beta*(vertices[b+2]-az)+gamma*(vertices[c+2]-az);
                    if(depth<zbuffer[idx]){pixels[idx]=rgb;hits[idx]=k;zbuffer[idx]=depth;}
                }
            }
        }
    }
}
