package dev.arrow.apk.drawing;

/** Column-major scene and camera matrices. All callers supply separate, reusable storage. */
final class UniversalMatrices {
    private UniversalMatrices(){}
    static void model(float[] m,double px,double py,double pz,double rx,double ry,double rz){
        double a=Math.toRadians(rx),b=Math.toRadians(ry),c=Math.toRadians(rz);
        double sx=Math.sin(a),cx=Math.cos(a),sy=Math.sin(b),cy=Math.cos(b),sz=Math.sin(c),cz=Math.cos(c);
        m[0]=(float)(cz*cy);m[1]=(float)(sz*cy);m[2]=(float)-sy;m[3]=0;
        m[4]=(float)(cz*sy*sx-sz*cx);m[5]=(float)(sz*sy*sx+cz*cx);m[6]=(float)(cy*sx);m[7]=0;
        m[8]=(float)(cz*sy*cx+sz*sx);m[9]=(float)(sz*sy*cx-cz*sx);m[10]=(float)(cy*cx);m[11]=0;
        m[12]=(float)px;m[13]=(float)py;m[14]=(float)pz;m[15]=1;
    }
    static void multiply(float[] out,float[] a,float[] b){
        for(int i=0;i<16;i+=4)for(int r=0;r<4;r++)
            out[i+r]=a[r]*b[i]+a[4+r]*b[i+1]+a[8+r]*b[i+2]+a[12+r]*b[i+3];
    }
    static void camera(float[] out,float[] view,float[] proj,UniversalOrbit orbit,double aspect,
                       double near,double far,boolean ortho,double[] eye){
        orbit.eye(aspect,eye);double sa=Math.sin(orbit.yaw),ca=Math.cos(orbit.yaw),sp=Math.sin(orbit.pitch),cp=Math.cos(orbit.pitch);
        double ux=-sa*sp,uy=cp,uz=-ca*sp, bx=sa*cp,by=sp,bz=ca*cp;
        view[0]=(float)ca;view[4]=0;view[8]=(float)-sa;view[12]=(float)(-ca*eye[0]+sa*eye[2]);
        view[1]=(float)ux;view[5]=(float)uy;view[9]=(float)uz;view[13]=(float)(-ux*eye[0]-uy*eye[1]-uz*eye[2]);
        view[2]=(float)bx;view[6]=(float)by;view[10]=(float)bz;view[14]=(float)(-bx*eye[0]-by*eye[1]-bz*eye[2]);
        view[3]=view[7]=view[11]=0;view[15]=1;java.util.Arrays.fill(proj,0);
        if(ortho){double hh=orbit.span/Math.min(aspect,1);proj[0]=(float)(1/(hh*aspect));proj[5]=(float)(1/hh);
            proj[10]=(float)(-2/(far-near));proj[14]=(float)(-(far+near)/(far-near));proj[15]=1;}
        else {double f=1/Math.tan(Math.toRadians(21));proj[0]=(float)(f/aspect);proj[5]=(float)f;
            proj[10]=(float)((far+near)/(near-far));proj[14]=(float)(2*far*near/(near-far));proj[11]=-1;}
        multiply(out,proj,view);
    }
}
