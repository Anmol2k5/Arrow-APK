package dev.arrow.apk.drawing;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Self-contained glTF 2 binary encoding for validated Arrow geometry. Native callers
 * may pass untrusted data: validation/budgets run here again, before constructing any meshes.
 * A semantic transform node and a child dimensioned mesh keep parent dimensions from
 * stretching child translations. Identical geometry attributes share accessors and storage. */
public final class UniversalGlb {
    private UniversalGlb(){}
    static final int MAX_JSON=512*1024, MAX_GLB=8*1024*1024;
    static final int MAGIC=0x46546c67, JSON=0x4e4f534a, BIN=0x004e4942;
    private static final Pattern ID=Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,47}"), COLOR=Pattern.compile("#[A-Fa-f0-9]{6}");
    private static final Set<String> SHAPES=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(UniversalGeometry.SHAPES)));
    static IllegalArgumentException bad(){return new IllegalArgumentException("Invalid or unsupported 3D data");}
    static final class Node {
        String id,parent,shape,color,finish;int turns=5;boolean visible;double opacity;double[] pos,rot,scale,spin;double[][] profile;
    }
    /** Throws IllegalArgumentException on invalid data or exceeded memory/draw budgets.
     * quality: 0 low / 1 medium / 2 high. Small-device limits are enforced by UI validation;
     * native always enforces its hard cap and actual total draw triangle budget. */
    public static byte[] encode(String sceneJson,int quality) {
        return make(sceneJson,quality,false);
    }
    /** Also writes interoperable glTF rotation clips for single-axis spinning components.
     * Other app-specific lesson/interaction behavior is not baked into glTF. */
    public static byte[] encodeForExport(String sceneJson,int quality){
        return make(sceneJson,quality,true);
    }
    private static byte[] make(String text,int quality,boolean clips){
        if(quality<0||quality>2||text==null||text.length()>MAX_JSON)throw bad();
        guardJson(text,MAX_JSON);
        try {
            JSONObject s=new JSONObject(text);
            only(s,"version","id","title","nodes","steps","groups","lockedIds");
            if(num(s.get("version"),1,1)!=1)throw bad();
            String sceneId=id(s.get("id")),title=label(s.get("title"),100);
            JSONArray inputs=s.getJSONArray("nodes"); int count=inputs.length();
            if(count==0||count>512)throw bad();
            Node[] spec=new Node[count];Map<String,Integer> byId=new HashMap<>();
            for(int i=0;i<count;i++){
                JSONObject j=inputs.getJSONObject(i);
                only(j,"id","name","parentId","shape","color","position","rotation","scale","visible","opacity","spin","finish","turns","profile");
                Node n=new Node();spec[i]=n;n.id=id(j.get("id"));if(byId.put(n.id,i)!=null)throw bad();
                label(j.get("name"),80);n.parent=j.has("parentId")?id(j.get("parentId")):null;
                Object shape=j.get("shape"),col=j.get("color");
                if(!(shape instanceof String)||!SHAPES.contains(shape)||!(col instanceof String)||!COLOR.matcher((String)col).matches())throw bad();
                n.shape=(String)shape;n.color=((String)col).toUpperCase(Locale.ROOT);
                n.profile=readProfile(j,n.shape);
                n.pos=vec(j.getJSONArray("position"),-1000,1000);n.rot=vec(j.getJSONArray("rotation"),-3600,3600);
                n.scale=vec(j.getJSONArray("scale"),.001,1000);n.spin=j.has("spin")?vec(j.getJSONArray("spin"),-720,720):null;
                if(!(j.get("visible") instanceof Boolean))throw bad();n.visible=j.getBoolean("visible");
                n.opacity=num(j.get("opacity"),0,1);
                if(j.has("turns")){double turns=num(j.get("turns"),1,200);if(!"spring".equals(n.shape)||turns!=Math.rint(turns))throw bad();n.turns=(int)turns;}
                n.finish=j.has("finish")?j.getString("finish"):"legacy";
                if(j.has("finish")&&!Arrays.asList("paint","alloy","copper","rubber","glass","matte").contains(n.finish))throw bad();
            }
            if(s.has("groups")){
                JSONArray gs=s.getJSONArray("groups");if(gs.length()>count/2)throw bad();
                Set<String> groups=new HashSet<>(),members=new HashSet<>();
                for(int i=0;i<gs.length();i++){
                    JSONObject g=gs.getJSONObject(i);only(g,"id","name","members");
                    String gid=id(g.get("id"));if(byId.containsKey(gid)||!groups.add(gid))throw bad();
                    label(g.get("name"),80);JSONArray ids=g.getJSONArray("members");
                    if(ids.length()<2||ids.length()>count)throw bad();
                    for(int j=0;j<ids.length();j++){String k=id(ids.get(j));if(!byId.containsKey(k)||!members.add(k))throw bad();}
                }
            }
            if(s.has("lockedIds")){
                JSONArray ids=s.getJSONArray("lockedIds");Set<String> used=new HashSet<>();
                if(ids.length()>count)throw bad();
                for(int j=0;j<ids.length();j++){String k=id(ids.get(j));if(!byId.containsKey(k)||!used.add(k))throw bad();}
            }
            if(s.has("steps")){
                JSONArray steps=s.getJSONArray("steps");if(steps.length()>32)throw bad();
                for(int k=0;k<steps.length();k++){
                    JSONObject step=steps.getJSONObject(k);only(step,"caption","targets");label(step.get("caption"),600);
                    JSONArray targets=step.getJSONArray("targets");if(targets.length()>32)throw bad();Set<String> unique=new HashSet<>();
                    for(int n=0;n<targets.length();n++){String tid=id(targets.get(n));if(!unique.add(tid)||!byId.containsKey(tid))throw bad();}
                }
            }
            boolean[] shown=new boolean[count];
            for(int i=0;i<count;i++){
                Node p=spec[i];shown[i]=p.visible;
                for(int k=0;p.parent!=null;k++){
                    Integer parent=byId.get(p.parent);
                    if(k>=16||parent==null||parent==i)throw bad();
                    p=spec[parent];shown[i]&=p.visible;
                }
            }
            Out out=new Out(); JSONArray nodes=new JSONArray(),roots=new JSONArray(), materials=new JSONArray(),meshes=new JSONArray();
            Map<String,Integer> materialIds=new HashMap<>(), meshIds=new HashMap<>();Map<String,int[]> geometry=new HashMap<>();
            JSONArray[] children=new JSONArray[count];long work=0;
            for(int i=0;i<count;i++){Node n=spec[i];children[i]=new JSONArray();
                nodes.put(new JSONObject().put("name",n.id).put("translation",arr(n.pos)).put("rotation",arr(quat(n.rot))));
            }
            JSONArray animations=new JSONArray();
            for(int i=0;i<count;i++){
                Node n=spec[i];
                if(n.parent==null)roots.put(i);else children[byId.get(n.parent)].put(i);
                if(!shown[i]||n.opacity==0)continue;
                UniversalGeometry.Mesh g=UniversalGeometry.mesh(n.shape,quality,n.turns,n.profile);
                work+=g.indices.length/3;
                if(work>new long[]{400_000,1_000_000,2_000_000}[quality])throw bad();
                String geoKey=n.shape+"/"+n.turns+(n.profile==null?"":Arrays.deepToString(n.profile));int[] a=geometry.get(geoKey);
                if(a==null){
                    float[] min={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY},max={-min[0],-min[1],-min[2]};
                    for(int k=0;k<g.positions.length;k++){int z=k%3;min[z]=Math.min(min[z],g.positions[k]);max[z]=Math.max(max[z],g.positions[k]);}
                    a=new int[]{out.floats(g.positions,"VEC3",3,34962,min,max),out.floats(g.normals,"VEC3",3,34962,null,null),
                        out.floats(g.uv,"VEC2",2,34962,null,null),out.indices(g.indices)};
                    geometry.put(geoKey,a);
                }
                String matKey=n.color+"/"+n.opacity+"/"+n.finish;Integer mat=materialIds.get(matKey);
                if(mat==null){
                    mat=materials.length();materialIds.put(matKey,mat);JSONArray base=new JSONArray();
                    for(int c=0;c<3;c++){
                        double srgb=Integer.parseInt(n.color.substring(c*2+1,c*2+3),16)/255.;
                        base.put(srgb<=.04045?srgb/12.92:Math.pow((srgb+.055)/1.055,2.4));
                    }
                    base.put(n.opacity);
                    double metallic=switch(n.finish){case "alloy"->.84;case "copper"->.90;case "paint"->.05;case "legacy"->.12;default->0.;};
                    double rough=switch(n.finish){case "alloy"->.34;case "copper"->.31;case "paint"->.30;case "rubber"->.9;case "glass"->.14;case "matte"->.75;default->.46;};
                    JSONObject m=new JSONObject().put("name",n.finish+" "+mat).put("pbrMetallicRoughness",new JSONObject()
                        .put("baseColorFactor",base).put("metallicFactor",metallic).put("roughnessFactor",rough)).put("doubleSided",true);
                    if(n.opacity<1)m.put("alphaMode","BLEND");materials.put(m);
                }
                String meshKey=geoKey+"/"+mat;Integer mesh=meshIds.get(meshKey);
                if(mesh==null){mesh=meshes.length();meshIds.put(meshKey,mesh);JSONObject attr=new JSONObject()
                    .put("POSITION",a[0]).put("NORMAL",a[1]).put("TEXCOORD_0",a[2]);
                    meshes.put(new JSONObject().put("name",n.shape).put("primitives",new JSONArray().put(new JSONObject()
                        .put("attributes",attr).put("indices",a[3]).put("material",mat).put("mode",4))));
                }
                children[i].put(nodes.length());nodes.put(new JSONObject().put("name","#mesh:"+n.id).put("mesh",mesh).put("scale",arr(n.scale)));
                if(clips&&n.spin!=null)clip(out,animations,n,i);
            }
            for(int i=0;i<count;i++)if(children[i].length()>0)nodes.getJSONObject(i).put("children",children[i]);
            JSONObject base=new JSONObject().put("asset",new JSONObject().put("version","2.0").put("generator","Arrow Universal 3D"))
                .put("scene",0).put("scenes",new JSONArray().put(new JSONObject().put("nodes",roots).put("name",title)))
                .put("nodes",nodes).put("extras",new JSONObject().put("arrowSceneId",sceneId));
            if(materials.length()>0)base.put("materials",materials).put("meshes",meshes);
            if(animations.length()>0)base.put("animations",animations);
            return out.finish(base);
        }catch(JSONException|ArithmeticException e){throw bad();}
    }
    static void only(JSONObject o,String... allowed){
        Set<String> keys=new HashSet<>(Arrays.asList(allowed));
        for(Iterator<String> i=o.keys();i.hasNext();)if(!keys.contains(i.next()))throw bad();
    }
    // Android's legacy JSONObject parser accepts comments, single quotes, duplicate keys and
    // permissive number forms. Screen the exact grammar/depth first, then parse canonical data.
    static void guardJson(String s,int limit){
        if(s.length()>limit||s.getBytes(StandardCharsets.UTF_8).length>limit)throw bad();
        Strict reader=new Strict(s);reader.ws();reader.value(0);reader.ws();if(reader.i!=s.length())throw bad();
    }
    private static final class Strict{
        final String s;int i,tokens;Strict(String s){this.s=s;}
        char peek(){return i==s.length()?0:s.charAt(i);}
        void ws(){while(i<s.length()){char c=peek();if(c!=' '&&c!='\n'&&c!='\r'&&c!='\t')break;i++;}}
        void need(char c){if(peek()!=c)throw bad();i++;}
        void value(int depth){
            if(depth>32||++tokens>180_000)throw bad();ws();char c=peek();
            if(c=='{'){
                i++;ws();if(peek()=='}'){i++;return;}Set<String> keys=new HashSet<>();
                for(;;){String key=string(true);if(keys.size()>256||!keys.add(key))throw bad();ws();need(':');value(depth+1);ws();
                    if(peek()=='}'){i++;return;}need(',');ws();}
            }else if(c=='['){
                i++;ws();if(peek()==']'){i++;return;}int count=0;
                for(;;){if(++count>8192)throw bad();value(depth+1);ws();if(peek()==']'){i++;return;}need(',');ws();}
            }else if(c=='"')string(false);
            else if(c=='t'&&s.startsWith("true",i))i+=4;
            else if(c=='f'&&s.startsWith("false",i))i+=5;
            else if(c=='n'&&s.startsWith("null",i))i+=4;
            else number();
        }
        static boolean digit(char c){return c>='0'&&c<='9';}
        void digits(){if(!digit(peek()))throw bad();while(digit(peek()))i++;}
        void number(){int a=i;if(peek()=='-')i++;if(peek()=='0')i++;else digits();
            if(peek()=='.'){i++;digits();}if(peek()=='e'||peek()=='E'){i++;if(peek()=='-'||peek()=='+')i++;digits();}
            if(i-a>64)throw bad();
        }
        String string(boolean key){
            need('"');StringBuilder out=key?new StringBuilder():null;boolean paired=false;
            for(;;){if(i>=s.length())throw bad();char c=s.charAt(i++);if(c=='"'){if(paired)throw bad();break;}if(c<32)throw bad();
                if(c=='\\'){if(i>=s.length())throw bad();c=s.charAt(i++);
                    switch(c){case '"','\\','/'->{} case 'b'->c=8;case 'f'->c=12;case 'n'->c=10;case 'r'->c=13;case 't'->c=9;
                    case 'u'->{if(i+4>s.length())throw bad();int n=0;for(int j=0;j<4;j++){char h=s.charAt(i++);int v=h>='0'&&h<='9'?h-'0':h>='A'&&h<='F'?h-'A'+10:h>='a'&&h<='f'?h-'a'+10:-1;if(v<0)throw bad();n=(n<<4)|v;}c=(char)n;}
                    default->throw bad();}
                }
                if(paired){if(!Character.isLowSurrogate(c))throw bad();paired=false;}
                else if(Character.isHighSurrogate(c))paired=true;else if(Character.isLowSurrogate(c))throw bad();
                if(key){if(out.length()>=128)throw bad();out.append(c);}
            }return key?out.toString():null;
        }
    }
    private static String id(Object o){if(!(o instanceof String s)||!ID.matcher(s).matches()||s.equals("constructor")||s.equals("prototype"))throw bad();return s;}
    private static String label(Object o,int size){
        if(!(o instanceof String s)||s.trim().isEmpty()||s.length()>size)throw bad();
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<32||c>=127&&c<=159||c>=0x2028&&c<=0x202e||c>=0x2066&&c<=0x2069)throw bad();}
        return s;
    }
    static double[][] readProfile(JSONObject obj,String shape)throws JSONException{
        boolean turn=shape.equals("lathe");
        if(!turn&&!shape.equals("extrusion")){if(obj.has("profile"))throw bad();return null;}
        JSONArray ps=obj.getJSONArray("profile");if(ps.length()<(turn?2:3)||ps.length()>16)throw bad();
        double[][] p=new double[ps.length()][];
        for(int i=0;i<p.length;i++){JSONArray a=ps.getJSONArray(i);if(a.length()!=2)throw bad();p[i]=new double[]{num(a.get(0),turn?0:-.5,.5),num(a.get(1),-.5,.5)};}
        UniversalGeometry.checkProfile(shape,p);return p;
    }
    static double num(Object o,double min,double max){if(!(o instanceof Number))throw bad();double v=((Number)o).doubleValue();
        if(!Double.isFinite(v)||v<min||v>max)throw bad();return v;}
    static double[] vec(JSONArray a,double min,double max)throws JSONException{
        if(a.length()!=3)throw bad();return new double[]{num(a.get(0),min,max),num(a.get(1),min,max),num(a.get(2),min,max)};
    }
    static JSONArray arr(double[] v)throws JSONException{JSONArray a=new JSONArray();for(double d:v)a.put(d);return a;}
    // glTF rotation [x,y,z,w] encodes Rz * Ry * Rx; physical application X, then Y, then Z.
    static double[] quat(double[] e){
        double x=e[0]*Math.PI/360,y=e[1]*Math.PI/360,z=e[2]*Math.PI/360;
        double sx=Math.sin(x),cx=Math.cos(x),sy=Math.sin(y),cy=Math.cos(y),sz=Math.sin(z),cz=Math.cos(z);
        return new double[]{sx*cy*cz-cx*sy*sz,cx*sy*cz+sx*cy*sz,cx*cy*sz-sx*sy*cz,cx*cy*cz+sx*sy*sz};
    }
    private static void clip(Out out,JSONArray clips,Node n,int idx)throws JSONException{
        int axis=-1;for(int i=0;i<3;i++)if(n.spin[i]!=0){if(axis>=0)return;axis=i;} if(axis<0)return;
        double duration=360/Math.abs(n.spin[axis]);if(duration>86400)return;
        float[] times=new float[5],rots=new float[20];double[] last=null;
        for(int k=0;k<5;k++){
            times[k]=(float)(duration*k/4);double[] e=n.rot.clone();e[axis]+=Math.copySign(90*k,n.spin[axis]);double[] q=quat(e);
            if(last!=null&&q[0]*last[0]+q[1]*last[1]+q[2]*last[2]+q[3]*last[3]<0)for(int j=0;j<4;j++)q[j]=-q[j];
            for(int j=0;j<4;j++)rots[k*4+j]=(float)q[j]; last=q;
        }
        int t=out.floats(times,"SCALAR",1,0,new float[]{0},new float[]{times[4]}),r=out.floats(rots,"VEC4",4,0,null,null);
        clips.put(new JSONObject().put("name","Spin "+n.id).put("samplers",new JSONArray().put(new JSONObject().put("input",t).put("output",r).put("interpolation","LINEAR")))
            .put("channels",new JSONArray().put(new JSONObject().put("sampler",0).put("target",new JSONObject().put("node",idx).put("path","rotation")))));
    }
    static final class Out{
        final ByteArrayOutputStream bin=new ByteArrayOutputStream();final JSONArray accessors=new JSONArray(),views=new JSONArray();
        static ByteBuffer le(int len){return ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN);}
        void pad(){while((bin.size()&3)!=0)bin.write(0);}
        int view(byte[] b,int target)throws JSONException{pad();int start=bin.size();if((long)start+b.length>MAX_GLB)throw bad();
            bin.write(b,0,b.length);int i=views.length();JSONObject v=new JSONObject().put("buffer",0).put("byteOffset",start).put("byteLength",b.length);
            if(target!=0)v.put("target",target);views.put(v);return i;}
        int floats(float[] data,String type,int stride,int target,float[] min,float[] max)throws JSONException{
            ByteBuffer b=le(data.length*4);b.asFloatBuffer().put(data);
            JSONObject a=new JSONObject().put("bufferView",view(b.array(),target)).put("componentType",5126).put("count",data.length/stride).put("type",type);
            if(min!=null){JSONArray l=new JSONArray(),h=new JSONArray();for(int i=0;i<min.length;i++){l.put(min[i]);h.put(max[i]);}a.put("min",l).put("max",h);}
            int i=accessors.length();accessors.put(a);return i;
        }
        int indices(short[] indices)throws JSONException{
            ByteBuffer b=le(indices.length*2);b.asShortBuffer().put(indices);int i=accessors.length();
            accessors.put(new JSONObject().put("bufferView",view(b.array(),34963)).put("componentType",5123).put("count",indices.length).put("type","SCALAR"));return i;
        }
        byte[] finish(JSONObject root)throws JSONException{
            if(bin.size()>0)root.put("buffers",new JSONArray().put(new JSONObject().put("byteLength",bin.size()))).put("accessors",accessors).put("bufferViews",views);
            pad();byte[] j=root.toString().getBytes(StandardCharsets.UTF_8);int jp=(j.length+3)&~3,sz=20+jp+(bin.size()>0?8+bin.size():0);
            if(sz>MAX_GLB)throw bad();ByteBuffer o=le(sz);o.putInt(MAGIC).putInt(2).putInt(sz);o.putInt(jp).putInt(JSON).put(j);
            while(o.position()<20+jp)o.put((byte)32);if(bin.size()>0)o.putInt(bin.size()).putInt(BIN).put(bin.toByteArray());return o.array();
        }
    }
}
