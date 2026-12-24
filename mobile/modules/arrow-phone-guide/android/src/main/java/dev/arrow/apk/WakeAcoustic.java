package dev.arrow.apk;

import java.io.*;
import java.util.*;

/**
 * Speaker-enrolled phrase spotter. Runs only on local mono PCM, no ASR, cloud,
 * or transcripts. Templates are 12-dimensional log-mel cepstra, not raw audio.
 * Voice enrollment is not identity verification or authorization for an action.
 */
public final class WakeAcoustic {
  public static final int RATE=16000, HOP=160, WINDOW=400, MAX_SAMPLES=RATE*2;
  private static final int BINS=24,DIM=12,FFT=512;
  private static final double[] HAM=new double[WINDOW], COS=new double[FFT/2], SIN=new double[FFT/2];
  private static final double[][] DCT=new double[DIM][BINS];
  private static final int[] EDGES=new int[BINS+2];
  static {
    for(int i=0;i<WINDOW;i++) HAM[i]=.54-.46*Math.cos(2*Math.PI*i/(WINDOW-1));
    for(int i=0;i<FFT/2;i++){COS[i]=Math.cos(2*Math.PI*i/FFT); SIN[i]=-Math.sin(2*Math.PI*i/FFT);}
    for(int i=0;i<DIM;i++)for(int j=0;j<BINS;j++)DCT[i][j]=Math.cos(Math.PI*(i+1)*(j+.5)/BINS);
    double lo=2595*Math.log10(1+80./700),hi=2595*Math.log10(1+7200./700);
    for(int i=0;i<EDGES.length;i++){double hz=700*(Math.pow(10,(lo+(hi-lo)*i/(BINS+1))/2595)-1);EDGES[i]=(int)Math.floor((FFT+1)*hz/RATE);}
  }
  private WakeAcoustic(){}
  public static float rms(short[] x,int off,int n){
    double v=0;for(int i=off;i<off+n;i++){double sample=x[i];v+=sample*sample;}return n==0?0:(float)Math.sqrt(v/n);
  }
  static float[][] features(short[] x,int len){
    if(len>MAX_SAMPLES||len<3200||len>x.length)return new float[0][];
    float peak=0; for(int p=0;p+HOP<=len;p+=HOP)peak=Math.max(peak,rms(x,p,HOP));
    if(peak<130)return new float[0][];
    float floor=Math.max(100,peak*.065f); int first=-1,last=-1,voiced=0;
    for(int p=0;p+HOP<=len;p+=HOP){if(rms(x,p,HOP)>=floor){if(first<0)first=p;last=p+HOP;voiced++;}}
    if(voiced<18||first<0||last-first<3200)return new float[0][];
    first=Math.max(0,first-HOP);last=Math.min(len,last+HOP);
    int frames=1+(last-first-WINDOW)/(2*HOP);
    float[][] out=new float[frames][DIM]; double[] re=new double[FFT], im=new double[FFT], log=new double[BINS];
    // Estimate stationary room noise only from quiet lead/trailing samples. Never use speech
    // onset itself as a noise profile. The estimate is discarded with this single utterance.
    double[] background=new double[FFT/2+1];int quiet=0;
    for(int p=0;p+WINDOW<=len&&quiet<12;p+=WINDOW){
      float room=rms(x,p,WINDOW);if(room<5||room>Math.min(peak*.09f,250f))continue;
      Arrays.fill(re,0);Arrays.fill(im,0);
      for(int i=0;i<WINDOW;i++){int k=p+i;re[i]=(x[k]-.94*(k>0?x[k-1]:0))*HAM[i];}fft(re,im);
      for(int k=0;k<background.length;k++)background[k]+=re[k]*re[k]+im[k]*im[k];quiet++;
    }
    for(int k=0;k<background.length;k++)background[k]=quiet==0?0:1.3*background[k]/quiet;
    for(int f=0;f<frames;f++){
      int start=first+f*2*HOP; Arrays.fill(re,0);Arrays.fill(im,0);
      for(int i=0;i<WINDOW;i++){int off=start+i;re[i]=(x[off]-.94*(off>0?x[off-1]:0))*HAM[i];}
      fft(re,im);
      for(int i=0;i<=FFT/2;i++)re[i]=Math.max(0,re[i]*re[i]+im[i]*im[i]-background[i]);
      double strongest=1;
      for(int i=0;i<BINS;i++){
        int a=EDGES[i],b=EDGES[i+1],c=EDGES[i+2];double v=0;
        for(int j=a;j<b;j++)v+=re[j]*(j-a)/(b-a);
        for(int j=b;j<c;j++)v+=re[j]*(c-j)/(c-b);
        log[i]=v; strongest=Math.max(strongest,v);
      }
      // Floor inaudible bands relative to this frame, so faint broadband noise does not dominate log cepstra.
      for(int i=0;i<BINS;i++) log[i]=Math.log(Math.max(strongest*.0004,log[i]));
      for(int i=0;i<DIM;i++){double v=0;for(int j=0;j<BINS;j++)v+=log[j]*DCT[i][j];out[f][i]=(float)(v/BINS);}
    } return out;
  }
  private static void fft(double[] re,double[] im){
    for(int i=1,j=0;i<FFT;i++){int bit=FFT>>1;for(;(j&bit)!=0;bit>>=1)j^=bit;j^=bit;if(i<j){double t=re[j];re[j]=re[i];re[i]=t;}}
    for(int len=2;len<=FFT;len<<=1){int half=len/2,stride=FFT/len;for(int i=0;i<FFT;i+=len)for(int j=0;j<half;j++){
      int a=i+j,b=a+half,k=stride*j;double br=re[b]*COS[k]-im[b]*SIN[k],bi=re[b]*SIN[k]+im[b]*COS[k];re[b]=re[a]-br;im[b]=im[a]-bi;re[a]+=br;im[a]+=bi;}}
  }
  static double distance(float[][] a,float[][] b){
    int n=a.length,m=b.length;if(n<10||m<10||n>m*1.85||m>n*1.85)return 100;
    double[] prev=new double[m+1],cur=new double[m+1];Arrays.fill(prev,1e9);prev[0]=0;
    for(int i=1;i<=n;i++){Arrays.fill(cur,1e9);double center=(double)i*m/n;int band=Math.max(4,(int)(m*.24));
      for(int j=Math.max(1,(int)center-band);j<=Math.min(m,(int)center+band);j++){
        double d=0;for(int k=0;k<DIM;k++){double v=a[i-1][k]-b[j-1][k];d+=v*v;}
        d=Math.sqrt(d/DIM);
        cur[j]=Math.min(prev[j-1]+2*d,Math.min(cur[j-1]+d+.015,prev[j]+d+.015));
      }double[] tmp=prev;prev=cur;cur=tmp;
    }return prev[m]/(n+m);
  }
  public static final class Model {
    private final List<float[][]> templates=new ArrayList<>();
    public int count(){return templates.size();}
    public boolean enroll(short[] samples,int len){
      float[][] f=features(samples,len);
      if(f.length<12||f.length>85||templates.size()>=3)return false;
      if(!templates.isEmpty()&&distance(f,templates.get(0))>.65)return false;
      templates.add(f);return true;
    }
    public double score(short[] samples,int len){
      if(count()!=3)return 100;float[][] f=features(samples,len);double[] ds=new double[3];
      for(int i=0;i<ds.length;i++)ds[i]=distance(f,templates.get(i));Arrays.sort(ds);
      return .55*ds[0]+.45*ds[1];
    }
    public boolean matches(short[] x,int n,int sensitivity){return score(x,n)<threshold(sensitivity);}
    public static double threshold(int sensitivity){return .095+.022*Math.max(0,Math.min(2,sensitivity));}
    public byte[] serialize() throws IOException{
      if(count()!=3)throw new IOException("Incomplete enrollment");
      ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(b);out.writeInt(0x41574b31);
      for(float[][] t:templates){out.writeInt(t.length);for(float[] frame:t)for(float v:frame)out.writeFloat(v);}out.close();return b.toByteArray();
    }
    public static Model read(byte[] bytes)throws IOException{
      if(bytes==null||bytes.length>14000)throw new IOException("Invalid enrollment");
      DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));if(in.readInt()!=0x41574b31)throw new IOException("Invalid enrollment");
      Model m=new Model();for(int i=0;i<3;i++){int n=in.readInt();if(n<12||n>85)throw new IOException("Invalid enrollment");
        float[][] t=new float[n][DIM];for(float[] frame:t)for(int k=0;k<DIM;k++){float v=in.readFloat();if(!Float.isFinite(v)||Math.abs(v)>100)throw new IOException("Invalid enrollment");frame[k]=v;}m.templates.add(t);}
      if(in.available()!=0)throw new IOException("Invalid enrollment");return m;
    }
  }
  /** Voice activity segmentation. Strict duration cap rejects continuous speech, never scans unlimited room audio. */
  public static final class Segmenter {
    // Wait through a short inter-word pause without changing the model's trailing context.
    private static final int END_BLOCKS=32, TAIL_BLOCKS=16;
    private final short[] audio=new short[MAX_SAMPLES+(END_BLOCKS-TAIL_BLOCKS)*HOP],lead=new short[HOP*4]; private int len,silent,head;private boolean speaking,discard;private float noise=75;
    public void reset(){Arrays.fill(audio,(short)0);Arrays.fill(lead,(short)0);len=silent=head=0;speaking=discard=false;noise=75;}
    public interface Segment {void receive(short[] x,int n);}
    public void feed(short[] block,Segment fn){
      if(block.length!=HOP)throw new IllegalArgumentException("10ms block required");
      float energy=rms(block,0,HOP);boolean speech=energy>Math.max(140,Math.min(noise*3,2000));
      if(!speaking&&!speech)noise=Math.max(35,noise*.98f+energy*.02f);
      if(speech&&!speaking){speaking=true;for(int j=0;j<lead.length;j++)audio[len++]=lead[(head+j)%lead.length];}
      if(speaking){
        if(len<=audio.length-HOP&&!discard){System.arraycopy(block,0,audio,len,HOP);len+=HOP;}else{discard=true;}
        silent=speech?0:silent+1;
        if(silent>=END_BLOCKS){
          int used=len-(END_BLOCKS-TAIL_BLOCKS)*HOP;
          if(!discard&&used>=4000&&used<=MAX_SAMPLES)fn.receive(audio,used);
          Arrays.fill(audio,(short)0);speaking=discard=false;len=silent=0;
        }
      }
      for(short s:block){lead[head]=s;head=(head+1)%lead.length;}
    }
  }
}
