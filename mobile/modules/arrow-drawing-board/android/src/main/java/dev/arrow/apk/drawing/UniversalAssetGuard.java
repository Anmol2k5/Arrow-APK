package dev.arrow.apk.drawing;

import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.Base64;
import java.util.zip.*;
import org.json.*;

/** Restricted offline glTF 2 importer. Never hand original untrusted JSON to the GPU
 * loader. Only a fully range-checked, bounded, canonical self-contained copy is returned.
 * Supports indexed triangle meshes, static PBR factors, single-scene TRS/matrix hierarchies,
 * bounded embedded PNG and opaque sRGB palette-tile UASTC textures, linear rotation clips, and bounded single skinning rigs. No external images, arbitrary extensions,
 * sparse/mesh-compressed data, morph weights, unbounded skeletons, unknown vertex streams or network IO. */
public final class UniversalAssetGuard {
    public static final int MAX_INPUT=8*1024*1024;
    static final int MAX_JSON=1024*1024,MAX_BINARY=7*1024*1024;
    public static final class Verified{
        public final byte[] glb; public final int meshes,triangles;
        Verified(byte[] g,int m,int t){glb=g;meshes=m;triangles=t;}
    }
    private UniversalAssetGuard(){}
    static IllegalArgumentException bad(){return UniversalGlb.bad();}
    static void require(boolean c){if(!c)throw bad();}
    static String utf8(byte[] b,int off,int len)throws CharacterCodingException{
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b,off,len)).toString();
    }
    public static Verified inspect(byte[] input){
        require(input!=null&&input.length>0&&input.length<=MAX_INPUT);
        try{
            ByteBuffer bytes=ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN);
            boolean glb=input.length>=12&&bytes.getInt(0)==UniversalGlb.MAGIC;
            String json;byte[] bin;
            if(glb){
                require(bytes.getInt(4)==2&&bytes.getInt(8)==input.length&&input.length>=28);
                int j=bytes.getInt(12);require(j>=2&&j<=MAX_JSON&&(j&3)==0&&20L+j+8<=input.length&&bytes.getInt(16)==UniversalGlb.JSON);
                int len=bytes.getInt(20+j);require(len>0&&len<=MAX_BINARY&&(len&3)==0&&28L+j+len==input.length&&bytes.getInt(24+j)==UniversalGlb.BIN);
                json=utf8(input,20,j);bin=Arrays.copyOfRange(input,28+j,input.length);
            }else{json=utf8(input,0,input.length);bin=null;}
            UniversalGlb.guardJson(json,glb?MAX_JSON:MAX_INPUT);JSONObject root=new JSONObject(json);
            JSONObject asset=root.getJSONObject("asset");
            only(root,"asset","scene","scenes","nodes","meshes","materials","buffers","bufferViews","accessors","animations","skins","images","samplers","textures","extensionsUsed","extensionsRequired","extras");
            // Extras can carry names or app content, never pass these arbitrary objects to gltfio.
            root.remove("extras");only(asset,"version","minVersion","generator","copyright");
            require("2.0".equals(asset.get("version"))&&(!asset.has("minVersion")||"2.0".equals(asset.get("minVersion"))));
            optionalString(asset,"generator",240);optionalString(asset,"copyright",1024);
            JSONObject buffer=array(root,"buffers",1,1).getJSONObject(0);
            only(buffer,"name","byteLength","uri");optionalString(buffer,"name",256);
            int binSize=integer(buffer.get("byteLength"),1,MAX_BINARY);
            if(glb){require(!buffer.has("uri")&&bin.length>=binSize&&bin.length<=binSize+3);}
            else{
                Object uri=buffer.get("uri");String prefix="data:application/octet-stream;base64,";
                require(uri instanceof String&&((String)uri).startsWith(prefix));
                String data=((String)uri).substring(prefix.length());require(data.length()==4L*((binSize+2)/3));
                bin=Base64.getDecoder().decode(data);require(bin.length==binSize);buffer.remove("uri");
            }
            byte[] safeBin=Arrays.copyOf(bin,binSize);Check c=new Check(root,safeBin);c.check();
            byte[] doc=root.toString().getBytes(StandardCharsets.UTF_8);require(doc.length<=MAX_JSON);
            int jp=(doc.length+3)&~3,bp=(binSize+3)&~3;int size=28+jp+bp;require(size<=MAX_INPUT);
            ByteBuffer canonical=ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
            canonical.putInt(UniversalGlb.MAGIC).putInt(2).putInt(size).putInt(jp).putInt(UniversalGlb.JSON).put(doc);
            while(canonical.position()<20+jp)canonical.put((byte)32);
            canonical.putInt(bp).putInt(UniversalGlb.BIN).put(safeBin);
            return new Verified(canonical.array(),c.meshCount,c.drawnTris);
        }catch(JSONException|CharacterCodingException|IndexOutOfBoundsException e){throw bad();}
    }
    private static void only(JSONObject o,String... keys){UniversalGlb.only(o,keys);}
    private static void optionalString(JSONObject o,String k,int max)throws JSONException{
        if(!o.has(k))return;Object s=o.get(k);require(s instanceof String&&((String)s).length()<=max);
        for(char c:((String)s).toCharArray())require(c>=32&&c!=127);
    }
    private static JSONArray array(JSONObject o,String k,int low,int max)throws JSONException{JSONArray a=o.getJSONArray(k);require(a.length()>=low&&a.length()<=max);return a;}
    static int integer(Object v,int low,int high){double n=UniversalGlb.num(v,low,high);require(n==Math.rint(n));return(int)n;}
    private static int opt(JSONObject o,String k,int fallback,int low,int high)throws JSONException{return o.has(k)?integer(o.get(k),low,high):fallback;}
    private static double[] tuple(JSONObject o,String k,int len,double lo,double hi)throws JSONException{
        JSONArray a=array(o,k,len,len);double[] d=new double[len];for(int i=0;i<len;i++)d[i]=UniversalGlb.num(a.get(i),lo,hi);return d;
    }
    // Strict static PNG: RGB, RGBA, luminance or indexed, 8 bpc, noninterlaced. Validate
    // the actual zlib stream row by row using O(width) memory; dimensions alone are insufficient.
    static long png(byte[] data,int off,int length,long budget){
        ByteBuffer b=ByteBuffer.wrap(data,off,length).slice().order(ByteOrder.BIG_ENDIAN);
        require(b.getLong()==0x89504e470d0a1a0aL);int width=0,height=0,channels=0,color=-1,palette=0,chunks=0;boolean end=false,started=false;
        java.io.ByteArrayOutputStream idat=new java.io.ByteArrayOutputStream();
        while(b.remaining()>=12){
            require(!end&&++chunks<=256);int len=b.getInt(),type=b.getInt(),start=b.position();
            require(len>=0&&(long)len+4<=b.remaining());CRC32 crc=new CRC32();crc.update(data,off+start-4,len+4);
            require(Integer.toUnsignedLong(b.getInt(start+len))==crc.getValue());
            if(chunks==1){require(type==0x49484452&&len==13);width=b.getInt();height=b.getInt();
                require(width>=1&&height>=1&&width<=2048&&height<=2048&&(long)width*height<=budget);
                require((b.get()&255)==8);color=b.get()&255;
                channels=switch(color){case 0,3->1;case 2->3;case 4->2;case 6->4;default->throw bad();};
                require(b.get()==0&&b.get()==0&&b.get()==0);
            }else if(type==0x504c5445){require(!started&&palette==0&&len>0&&len<=768&&len%3==0&&(color==3||color==2||color==6));palette=len/3;}
            else if(type==0x74524e53){require(!started&&(color==3&&palette>0&&len>=1&&len<=palette||color==0&&len==2||color==2&&len==6));}
            else if(type==0x49444154){require(len>0&&(color!=3||palette>0));started=true;idat.write(data,off+start,len);}
            else if(type==0x49454e44){require(started&&len==0);end=true;}
            else if(type==0x73524742){require(!started&&len==1&&(b.get(start)&255)<=3);}
            else if(type==0x67414d41){require(!started&&len==4&&b.getInt(start)>0);}
            else if(type==0x70485973){require(!started&&len==9);}
            else throw bad(); // No animation, compressed profiles, embedded metadata or unknown chunks.
            b.position(start+len+4);
        }
        require(end&&!b.hasRemaining());byte[] compressed=idat.toByteArray(),row=new byte[1+width*channels],previous=new byte[width*channels];
        Inflater z=new Inflater();
        try{
            z.setInput(compressed);
            for(int y=0;y<height;y++){int have=0;
                while(have<row.length){int n=z.inflate(row,have,row.length-have);require(n>0);have+=n;}
                int filter=row[0]&255;require(filter<=4);
                if(color==3){int left=0,upLeft=0;
                    for(int x=0;x<width;x++){int up=previous[x]&255,add=switch(filter){
                        case 0->0;case 1->left;case 2->up;case 3->(left+up)/2;default->paeth(left,up,upLeft);};
                        int decoded=((row[x+1]&255)+add)&255;require(decoded<palette);previous[x]=(byte)decoded;left=decoded;upLeft=up;}
                }
            }
            byte[] extra=new byte[1];require(z.inflate(extra)==0&&z.finished()&&z.getRemaining()==0);
        }catch(DataFormatException e){throw bad();}finally{z.end();}
        return(long)width*height;
    }
    private static int paeth(int a,int b,int c){int p=a+b-c,pa=Math.abs(p-a),pb=Math.abs(p-b),pc=Math.abs(p-c);return pa<=pb&&pa<=pc?a:pb<=pc?b:c;}
    // Narrow KHR_texture_basisu profile for color swatches, engineering decals, and teaching diagrams.
    // Every 4x4 UASTC tile must be the fixed-size solid-color mode 8, not a variable-length general block.
    // No supercompression/decompression, external bytes, multiple levels, layers, cubemaps or arbitrary metadata.
    private static final String BASIS="KHR_texture_basisu";
    private static final byte[] IDENT={(byte)0xab,0x4b,0x54,0x58,0x20,0x32,0x30,(byte)0xbb,0x0d,0x0a,0x1a,0x0a};
    private static final byte[] OPAQUE_SRGB_UASTC_DFD={
        44,0,0,0,0,0,0,0,2,0,40,0,(byte)166,1,2,0,3,3,0,0,16,0,0,0,0,0,0,0,0,0,127,0,0,0,0,0,0,0,0,0,-1,-1,-1,-1};
    static long ktxPalette(byte[] data,int off,int len,long budget){
        require(len>=160);ByteBuffer b=ByteBuffer.wrap(data,off,len).slice().order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<IDENT.length;i++)require(b.get(i)==IDENT[i]);
        int w=b.getInt(20),h=b.getInt(24);
        require(b.getInt(12)==0&&b.getInt(16)==1&&w>=4&&w<=1024&&h>=4&&h<=1024&&(w&3)==0&&(h&3)==0&&(long)w*h<=budget);
        require(b.getInt(28)==0&&b.getInt(32)==0&&b.getInt(36)==1&&b.getInt(40)==1&&b.getInt(44)==0);
        require(b.getInt(48)==104&&b.getInt(52)==44&&b.getLong(64)==0&&b.getLong(72)==0);
        for(int i=0;i<44;i++)require(b.get(104+i)==OPAQUE_SRGB_UASTC_DFD[i]);
        int kv=b.getInt(56),kvLen=b.getInt(60),end=148;
        require(kvLen>=0&&kvLen<=1024&&(kvLen&3)==0);
        if(kvLen==0)require(kv==0);else{
            require(kv==148&&kv+kvLen<=len);end=kv+kvLen;Set<String> keys=new HashSet<>();
            for(int pos=kv;pos<end;){
                require(end-pos>=4);int n=b.getInt(pos);pos+=4;require(n>=3&&n<=256&&n<=end-pos);
                int sep=0;while(sep<n&&b.get(pos+sep)!=0)sep++;
                require(sep>0&&sep<n-1&&b.get(pos+n-1)==0);
                for(int i=0;i<n-1;i++)if(i!=sep)require(b.get(pos+i)>=32&&b.get(pos+i)<=126);
                String key=new String(data,off+pos,sep,StandardCharsets.US_ASCII),val=new String(data,off+pos+sep+1,n-sep-2,StandardCharsets.US_ASCII);
                require(keys.add(key));if(key.equals("KTXorientation"))require(val.equals("rd"));
                else require(key.equals("KTXwriter")||key.equals("KTXwriterScParams"));
                int next=(pos+n+3)&~3;require(next<=end);for(int i=pos+n;i<next;i++)require(b.get(i)==0);pos=next;
            }
        }
        int at=(end+15)&~15,payload=w*h;require(b.getLong(80)==at&&b.getLong(88)==payload&&b.getLong(96)==payload&&at+payload==len);
        for(int i=end;i<at;i++)require(b.get(i)==0);
        for(int i=at;i<len;i+=16){
            require((b.get(i)&31)==0x17&&((b.getLong(i)>>>29)&255)==255);
            // Mode prefix (5), RGB+A (32), optional transcode hints (21); unused upper 70 bits zero.
            require((b.get(i+7)&0xfc)==0&&b.getLong(i+8)==0);
        }
        return (long)w*h;
    }
    static final class Slice {int at,length,stride,target;}
    static final class Acc {int type,width,shape,start,stride,count;double[] min,max;boolean used;}
    private static final class Check {
        JSONObject root; ByteBuffer bin;Slice[] slices;Acc[] ac;int meshCount,drawnTris,textureCount;boolean[] textured,compressedTextures;
        int[] meshTris,parent,meshIndex,meshMaxJoint;boolean[] weightedMesh;double[][] meshBounds,transforms;
        Check(JSONObject root,byte[] bin){this.root=root;this.bin=ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);}
        void check()throws JSONException{views();accessors();textures();int mats=materials();meshes(mats);nodes();skins();animations();for(Acc a:ac)require(a.used);}
        void views()throws JSONException{
            JSONArray views=array(root,"bufferViews",1,4096);slices=new Slice[views.length()];
            for(int i=0;i<slices.length;i++){JSONObject o=views.getJSONObject(i);only(o,"name","buffer","byteOffset","byteLength","byteStride","target");
                optionalString(o,"name",256);require(integer(o.get("buffer"),0,0)==0);Slice v=new Slice();slices[i]=v;
                v.at=opt(o,"byteOffset",0,0,bin.capacity());v.length=integer(o.get("byteLength"),1,bin.capacity());
                require((long)v.at+v.length<=bin.capacity());v.stride=opt(o,"byteStride",0,4,252);require((v.stride&3)==0);
                v.target=opt(o,"target",0,34962,34963);
            }
        }
        void accessors()throws JSONException{
            JSONArray raw=array(root,"accessors",1,4096);ac=new Acc[raw.length()];long budget=0;
            for(int i=0;i<ac.length;i++){
                JSONObject o=raw.getJSONObject(i);only(o,"name","bufferView","byteOffset","componentType","count","type","min","max","normalized");optionalString(o,"name",256);
                if(o.has("normalized"))require(Boolean.FALSE.equals(o.get("normalized")));
                Acc a=new Acc();ac[i]=a;a.type=integer(o.get("componentType"),5121,5126);require(a.type==5121||a.type==5123||a.type==5125||a.type==5126);
                a.width=a.type==5121?1:a.type==5123?2:4;
                a.shape=switch(o.getString("type")){case "SCALAR"->1;case "VEC2"->2;case "VEC3"->3;case "VEC4"->4;case "MAT4"->16;default->throw bad();};
                if(a.shape==16)require(a.type==5126);
                a.count=integer(o.get("count"),1,1_200_000);budget+=(long)a.count*a.shape;require(budget<=3_000_000);
                Slice s=slices[integer(o.get("bufferView"),0,slices.length-1)];int rel=opt(o,"byteOffset",0,0,s.length);
                a.start=s.at+rel;a.stride=s.stride==0?a.width*a.shape:s.stride;
                require(a.start%a.width==0&&rel%a.width==0&&a.stride>=a.width*a.shape&&a.stride%a.width==0);
                require((long)rel+(long)(a.count-1)*a.stride+a.width*a.shape<=s.length);
                if(o.has("min"))a.min=tuple(o,"min",a.shape,-1e9,1e9);
                if(o.has("max"))a.max=tuple(o,"max",a.shape,-1e9,1e9);
                if(a.min!=null&&a.max!=null)for(int j=0;j<a.shape;j++)require(a.min[j]<=a.max[j]);
                // Validate exactly the typed reads the renderer will perform, before GPU allocation.
                if(a.type==5126)for(int row=0;row<a.count;row++)for(int col=0;col<a.shape;col++)require(Double.isFinite(val(a,row,col))&&Math.abs(val(a,row,col))<=1e7);
            }
        }
        double val(Acc a,int row,int j){int at=a.start+a.stride*row+a.width*j;return switch(a.type){case 5121->bin.get(at)&255;case 5123->bin.getShort(at)&65535;case 5125->Integer.toUnsignedLong(bin.getInt(at));default->bin.getFloat(at);};}
        void textures()throws JSONException {
            boolean basis=root.has("extensionsUsed");require(basis==root.has("extensionsRequired"));
            if(basis)for(String key:new String[]{"extensionsUsed","extensionsRequired"})require(BASIS.equals(array(root,key,1,1).get(0)));
            if(!root.has("textures")){require(!basis&&!root.has("images")&&!root.has("samplers"));return;}
            JSONArray images=array(root,"images",1,8), ts=array(root,"textures",1,16);textureCount=ts.length();boolean[] ktx=new boolean[images.length()],usedKtx=new boolean[images.length()];compressedTextures=new boolean[textureCount];boolean any=false;long pixels=0;
            for(int i=0;i<images.length();i++){JSONObject v=images.getJSONObject(i);only(v,"name","bufferView","mimeType");optionalString(v,"name",240);
                ktx[i]="image/ktx2".equals(v.get("mimeType"));require(ktx[i]?basis:"image/png".equals(v.get("mimeType")));any|=ktx[i];Slice b=slices[integer(v.get("bufferView"),0,slices.length-1)];
                require(b.stride==0&&b.target==0&&b.length>=57&&b.length<=4*1024*1024);
                pixels+=ktx[i]?ktxPalette(bin.array(),b.at,b.length,4_194_304-pixels):png(bin.array(),b.at,b.length,4_194_304-pixels);require(pixels<=4_194_304);
            }
            require(any==basis);int samplers=0;boolean[] completeFilter=new boolean[16];if(root.has("samplers")){JSONArray sam=array(root,"samplers",1,16);samplers=sam.length();
                for(int i=0;i<sam.length();i++){JSONObject v=sam.getJSONObject(i);only(v,"name","magFilter","minFilter","wrapS","wrapT");optionalString(v,"name",240);
                    int mag=opt(v,"magFilter",9729,9728,9729),min=opt(v,"minFilter",9729,9728,9987);
                    require(mag==9728||mag==9729);require(min==9728||min==9729||min>=9984);completeFilter[i]=v.has("minFilter")&&(min==9728||min==9729);
                    for(String key:new String[]{"wrapS","wrapT"}){int t=opt(v,key,10497,0,33648);require(t==10497||t==33071||t==33648);}
                }
            }
            for(int i=0;i<ts.length();i++){JSONObject t=ts.getJSONObject(i);only(t,"name","sampler","source","extensions");optionalString(t,"name",240);
                if(t.has("extensions")){
                    require(basis&&!t.has("source"));JSONObject ext=t.getJSONObject("extensions");only(ext,BASIS);
                    JSONObject ref=ext.getJSONObject(BASIS);only(ref,"source");int img=integer(ref.get("source"),0,images.length()-1);
                    require(ktx[img]&&t.has("sampler")&&completeFilter[integer(t.get("sampler"),0,samplers-1)]);usedKtx[img]=true;compressedTextures[i]=true;
                }else require(!ktx[integer(t.get("source"),0,images.length()-1)]);
                if(t.has("sampler"))integer(t.get("sampler"),0,samplers-1);}
            for(int i=0;i<ktx.length;i++)require(!ktx[i]||usedKtx[i]);
        }
        boolean tex(JSONObject o,String key,String extra)throws JSONException{
            if(!o.has(key))return false;JSONObject t=o.getJSONObject(key);
            if(extra==null)only(t,"index","texCoord");else only(t,"index","texCoord",extra);
            int index=integer(t.get("index"),0,textureCount-1);require(!compressedTextures[index]||key.equals("baseColorTexture")||key.equals("emissiveTexture"));require(opt(t,"texCoord",0,0,0)==0);
            if(extra!=null&&t.has(extra))UniversalGlb.num(t.get(extra),0,extra.equals("scale")?8:1);return true;
        }
        int materials()throws JSONException{
            if(!root.has("materials"))return 0;JSONArray raw=array(root,"materials",1,1024);textured=new boolean[raw.length()];
            for(int i=0;i<raw.length();i++){JSONObject o=raw.getJSONObject(i);only(o,"name","pbrMetallicRoughness","emissiveFactor","doubleSided","alphaMode","alphaCutoff","normalTexture","occlusionTexture","emissiveTexture");optionalString(o,"name",256);
                textured[i]=tex(o,"normalTexture","scale")|tex(o,"emissiveTexture",null)|tex(o,"occlusionTexture","strength");
                if(o.has("alphaMode"))require(Arrays.asList("BLEND","MASK","OPAQUE").contains(o.get("alphaMode")));
                if(o.has("alphaCutoff"))UniversalGlb.num(o.get("alphaCutoff"),0,1);
                if(o.has("emissiveFactor"))tuple(o,"emissiveFactor",3,0,1);
                if(o.has("doubleSided"))require(o.get("doubleSided") instanceof Boolean);
                if(o.has("pbrMetallicRoughness")){JSONObject p=o.getJSONObject("pbrMetallicRoughness");only(p,"baseColorFactor","metallicFactor","roughnessFactor","baseColorTexture","metallicRoughnessTexture");
                    textured[i]|=tex(p,"baseColorTexture",null)|tex(p,"metallicRoughnessTexture",null);
                    if(p.has("baseColorFactor"))tuple(p,"baseColorFactor",4,0,1);for(String k:new String[]{"metallicFactor","roughnessFactor"})if(p.has(k))UniversalGlb.num(p.get(k),0,1);}
            }return raw.length();
        }
        Acc ref(JSONObject o,String k,int typ,int width)throws JSONException{
            Acc a=ac[integer(o.get(k),0,ac.length-1)];a.used=true;require((typ==0||a.type==typ)&&a.shape==width);return a;
        }
        static double[] emptyBounds(){return new double[]{1e20,1e20,1e20,-1e20,-1e20,-1e20};}
        void meshes(int mats)throws JSONException{
            JSONArray raw=array(root,"meshes",1,1024);meshCount=raw.length();meshTris=new int[meshCount];meshMaxJoint=new int[meshCount];weightedMesh=new boolean[meshCount];meshBounds=new double[meshCount][];long geometryChecks=0;
            for(int i=0;i<raw.length();i++){JSONObject o=raw.getJSONObject(i);only(o,"name","primitives");optionalString(o,"name",256);
                double[] bs=emptyBounds();meshBounds[i]=bs;
                JSONArray prim=array(o,"primitives",1,64);
                for(int j=0;j<prim.length();j++){JSONObject p=prim.getJSONObject(j);only(p,"mode","indices","attributes","material");
                    require(opt(p,"mode",4,4,4)==4);if(p.has("material"))integer(p.get("material"),0,mats-1);
                    JSONObject attrs=p.getJSONObject("attributes");only(attrs,"POSITION","NORMAL","TEXCOORD_0","JOINTS_0","WEIGHTS_0");
                    Acc pos=ref(attrs,"POSITION",5126,3);require(pos.count<=200_000&&pos.min!=null&&pos.max!=null);
                    boolean weights=attrs.has("WEIGHTS_0");require(weights==attrs.has("JOINTS_0")&&(j==0||weightedMesh[i]==weights));
                    weightedMesh[i]=weights;
                    if(weights){
                        require(root.has("skins")&&pos.count<=32_768);
                        Acc joints=ref(attrs,"JOINTS_0",0,4),w=ref(attrs,"WEIGHTS_0",5126,4);
                        require((joints.type==5121||joints.type==5123)&&joints.count==pos.count&&w.count==pos.count);
                        geometryChecks+=8L*pos.count;require(geometryChecks<=10_000_000);
                        int[] seen=new int[4];for(int k=0;k<pos.count;k++){
                            double sum=0;Arrays.fill(seen,-1);
                            for(int c=0;c<4;c++){
                                int joint=(int)val(joints,k,c);double influence=val(w,k,c);
                                require(joint<64&&influence>=0&&influence<=1);sum+=influence;
                                if(influence>0){for(int n=0;n<c;n++)require(seen[n]!=joint);seen[c]=joint;}
                                meshMaxJoint[i]=Math.max(meshMaxJoint[i],joint);
                            }require(Math.abs(sum-1)<.0001);
                        }
                    }
                    Acc ix=ref(p,"indices",0,1);require(ix.type!=5126&&ix.count%3==0);
                    geometryChecks+=(long)pos.count+ix.count;require(geometryChecks<=10_000_000);
                    Acc norm=attrs.has("NORMAL")?ref(attrs,"NORMAL",5126,3):null;
                    Acc uv=attrs.has("TEXCOORD_0")?ref(attrs,"TEXCOORD_0",5126,2):null;
                    if(norm!=null)require(norm.count==pos.count);if(uv!=null)require(uv.count==pos.count);
                    if(p.has("material")&&textured[integer(p.get("material"),0,mats-1)])require(uv!=null);
                    double[] actual=emptyBounds();
                    for(int k=0;k<pos.count;k++){double ns=0;for(int c=0;c<3;c++){double d=val(pos,k,c);actual[c]=Math.min(actual[c],d);actual[c+3]=Math.max(actual[c+3],d);
                        if(norm!=null){double z=val(norm,k,c);ns+=z*z;}}if(norm!=null)require(Math.abs(ns-1)<.02);}
                    for(int c=0;c<3;c++){double tol=Math.max(1e-6,1e-6*Math.max(Math.abs(actual[c]),Math.abs(actual[c+3])));
                        require(Math.abs(actual[c]-pos.min[c])<=tol&&Math.abs(actual[c+3]-pos.max[c])<=tol);
                        bs[c]=Math.min(bs[c],actual[c]);bs[c+3]=Math.max(bs[c+3],actual[c+3]);}
                    for(int k=0;k<ix.count;k++)require(val(ix,k,0)<pos.count);
                    meshTris[i]+=ix.count/3;require(meshTris[i]<=800_000);
                }
            }
        }
        void nodes()throws JSONException{
            JSONArray sceneList=array(root,"scenes",1,1);require(opt(root,"scene",0,0,0)==0);
            JSONObject scene=sceneList.getJSONObject(0);only(scene,"name","nodes");optionalString(scene,"name",256);
            JSONArray ns=array(root,"nodes",1,1536);int count=ns.length();parent=new int[count];meshIndex=new int[count];transforms=new double[count][];
            Arrays.fill(parent,-1);Arrays.fill(meshIndex,-1);
            for(int i=0;i<count;i++){JSONObject n=ns.getJSONObject(i);only(n,"name","mesh","skin","matrix","translation","rotation","scale","children");optionalString(n,"name",256);
                if(n.has("mesh"))meshIndex[i]=integer(n.get("mesh"),0,meshCount-1);
                boolean weighted=meshIndex[i]>=0&&weightedMesh[meshIndex[i]];
                require(n.has("skin")==weighted);
                if(weighted){require(integer(n.get("skin"),0,0)==0&&!n.has("matrix")&&!n.has("rotation")&&!n.has("scale")&&!n.has("translation"));}
                if(n.has("children")){JSONArray ch=array(n,"children",1,1024);for(int k=0;k<ch.length();k++){int id=integer(ch.get(k),0,count-1);require(parent[id]==-1&&id!=i);parent[id]=i;}}
                if(n.has("matrix")){require(!n.has("translation")&&!n.has("rotation")&&!n.has("scale"));double[] m=tuple(n,"matrix",16,-1e5,1e5);
                    require(m[3]==0&&m[7]==0&&m[11]==0&&m[15]==1);transforms[i]=m;}
                else{
                    double[] t=n.has("translation")?tuple(n,"translation",3,-1e5,1e5):new double[3];
                    double[] q=n.has("rotation")?tuple(n,"rotation",4,-1,1):new double[]{0,0,0,1};
                    double[] s=n.has("scale")?tuple(n,"scale",3,-1e4,1e4):new double[]{1,1,1};
                    double norm=q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3];require(Math.abs(1-norm)<.001);
                    double x=q[0],y=q[1],z=q[2],w=q[3];
                    transforms[i]=new double[]{(1-2*(y*y+z*z))*s[0],2*(x*y+w*z)*s[0],2*(x*z-w*y)*s[0],0,
                        2*(x*y-w*z)*s[1],(1-2*(x*x+z*z))*s[1],2*(y*z+w*x)*s[1],0,
                        2*(x*z+w*y)*s[2],2*(y*z-w*x)*s[2],(1-2*(x*x+y*y))*s[2],0,t[0],t[1],t[2],1};
                }
            }
            boolean[] rootNode=new boolean[count];JSONArray rr=array(scene,"nodes",1,count);
            for(int i=0;i<rr.length();i++){int ix=integer(rr.get(i),0,count-1);require(!rootNode[ix]&&parent[ix]<0);rootNode[ix]=true;}
            for(int i=0;i<count;i++){
                int p=i;double[] world=transforms[i];
                for(int depth=0;parent[p]>=0;depth++){require(depth<31);p=parent[p];world=mul(transforms[p],world);}
                require(rootNode[p]);
                for(double v:world)require(Double.isFinite(v)&&Math.abs(v)<=1e7);
                if(meshIndex[i]>=0){int mesh=meshIndex[i];drawnTris+=meshTris[mesh];require(drawnTris<=1_000_000);
                    double[] bb=meshBounds[mesh];for(int corner=0;corner<8;corner++)for(int j=0;j<3;j++){
                        double v=world[12+j];for(int k=0;k<3;k++)v+=world[4*k+j]*bb[k+(((corner>>>k)&1)*3)];
                        require(Double.isFinite(v)&&Math.abs(v)<=1e7);
                    }
                }
            }require(drawnTris>0);
        }
        double[] mul(double[] a,double[] b){double[] c=new double[16];for(int row=0;row<4;row++)for(int col=0;col<4;col++)for(int k=0;k<4;k++)c[row+4*col]+=a[row+4*k]*b[k+4*col];return c;}
        // First supported rig profile: one skin, up to 64 unique joints, identity root mesh,
        // four finite normalized float weights, shared rest hierarchy and bounded invertible binds.
        // Restrict all joint ancestors to rigid transforms so animation cannot magnify bind bounds.
        void skins()throws JSONException{
            if(!root.has("skins"))return;
            JSONObject skin=array(root,"skins",1,1).getJSONObject(0);only(skin,"name","joints","skeleton","inverseBindMatrices");optionalString(skin,"name",240);
            JSONArray ids=array(skin,"joints",1,64);Set<Integer> unique=new HashSet<>();int common=-1;
            JSONArray ns=root.getJSONArray("nodes");
            int skeleton=opt(skin,"skeleton",-1,0,parent.length-1);
            for(int i=0;i<ids.length();i++){
                int idx=integer(ids.get(i),0,parent.length-1);require(unique.add(idx));int p=idx;boolean contains=skeleton<0;
                for(;;){
                    JSONObject j=ns.getJSONObject(p);require(!j.has("matrix")&&!j.has("mesh"));
                    if(j.has("translation"))tuple(j,"translation",3,-1000,1000);
                    if(j.has("scale"))tuple(j,"scale",3,1,1);
                    contains|=p==skeleton;if(parent[p]<0)break;p=parent[p];
                }
                require(contains&&(common==-1||common==p));common=p;
            }
            if(skin.has("inverseBindMatrices")){
                Acc a=ref(skin,"inverseBindMatrices",5126,16);require(a.count==ids.length()&&a.stride==64);
                for(int i=0;i<a.count;i++){
                    double[] m=new double[16];for(int k=0;k<16;k++){m[k]=val(a,i,k);require(Math.abs(m[k])<=1000);}
                    require(m[3]==0&&m[7]==0&&m[11]==0&&m[15]==1);
                    double det=m[0]*(m[5]*m[10]-m[6]*m[9])-m[4]*(m[1]*m[10]-m[2]*m[9])+m[8]*(m[1]*m[6]-m[2]*m[5]);
                    require(Math.abs(det)>.000001&&Math.abs(det)<1000);
                }
            }
            int skinnedInstances=0;
            for(int i=0;i<parent.length;i++)if(meshIndex[i]>=0&&weightedMesh[meshIndex[i]]){
                require(parent[i]==-1&&meshMaxJoint[meshIndex[i]]<ids.length()&&++skinnedInstances<=8);
                for(double v:meshBounds[meshIndex[i]])require(Math.abs(v)<=1000);
            }
            require(skinnedInstances>0);
        }
        void animations()throws JSONException{
            if(!root.has("animations"))return;JSONArray anim=array(root,"animations",1,512);long work=0;
            for(int i=0;i<anim.length();i++){
                JSONObject a=anim.getJSONObject(i);only(a,"name","channels","samplers");optionalString(a,"name",256);
                JSONArray sam=array(a,"samplers",1,64),ch=array(a,"channels",1,64);boolean[] used=new boolean[sam.length()];
                for(int k=0;k<sam.length();k++){JSONObject s=sam.getJSONObject(k);only(s,"input","output","interpolation");
                    require(!s.has("interpolation")||"LINEAR".equals(s.get("interpolation")));
                    Acc input=ref(s,"input",5126,1),out=ref(s,"output",5126,4);require(input.count==out.count&&input.count>=2&&input.count<=4096);
                    work+=input.count;require(work<=100_000);double prev=-1;
                    for(int j=0;j<input.count;j++){double t=val(input,j,0);require(t>=0&&t>prev&&t<=86400);prev=t;double n=0;
                        for(int c=0;c<4;c++){double v=val(out,j,c);n+=v*v;}require(Math.abs(n-1)<.001);}
                }
                Set<Integer> targets=new HashSet<>();for(int k=0;k<ch.length();k++){JSONObject c=ch.getJSONObject(k);only(c,"sampler","target");
                    used[integer(c.get("sampler"),0,used.length-1)]=true;JSONObject t=c.getJSONObject("target");only(t,"node","path");
                    int idx=integer(t.get("node"),0,parent.length-1);require("rotation".equals(t.get("path"))&&targets.add(idx));
                    require(!root.getJSONArray("nodes").getJSONObject(idx).has("matrix"));}
                for(boolean u:used)require(u);
            }
        }
    }
}
