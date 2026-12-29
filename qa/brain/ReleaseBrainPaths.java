import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import jdk.internal.org.objectweb.asm.*;

// Build-time verification using the pinned JDK17 class reader. Never built into Android.
// Reads the ACTUAL unminified release AAR's compiled method instructions. Only direct
// method invocations count: a constant pool reference, source string or unused helper
// is not a path. Never promotes a possible static path to runtime success.
public final class ReleaseBrainPaths {
  record Key(String owner,String name,String desc) {
    public String toString(){return owner.substring(owner.lastIndexOf('/')+1)+"."+name+desc;}
  }
  record Seen(Key k, Seen from,int depth) {}
  final Map<Key, Set<Key>> calls = new HashMap<>();
  final Map<String, String> parents=new HashMap<>();
  final Map<String, Set<String>> interfaces = new HashMap<>();
  static final String PKG="dev/arrow/apk/";
  void load(Path file) throws Exception {
    try(JarFile jar=new JarFile(file.toFile())) {
      for(JarEntry entry: Collections.list(jar.entries())){
        if(!entry.getName().startsWith(PKG)||!entry.getName().endsWith(".class"))continue;
        try(InputStream in=jar.getInputStream(entry)){
          ClassReader reader=new ClassReader(in);
          String owner=reader.getClassName();
          parents.put(owner,reader.getSuperName());
          interfaces.put(owner,new HashSet<>(Arrays.asList(reader.getInterfaces())));
          reader.accept(new ClassVisitor(Opcodes.ASM8){
            // Sealed-class metadata is irrelevant to checking INVOKE instructions.
            @SuppressWarnings("deprecation") @Override public void visitPermittedSubclassExperimental(String subclass) {}
            @Override public MethodVisitor visitMethod(int access,String n,String d,String sig,String[] exceptions){
              Key key=new Key(owner,n,d);
              if(calls.containsKey(key))throw new IllegalArgumentException("Duplicate bytecode method: "+key);
              Set<Key> refs=new LinkedHashSet<>(); calls.put(key,refs);
              return new MethodVisitor(Opcodes.ASM8){
                @Override public void visitMethodInsn(int op,String cls,String method,String desc,boolean iface){
                  if(cls.startsWith(PKG)) refs.add(new Key(cls,method,desc));
                }
                // Lambda bodies are not synchronous calls. Do not follow bootstrap
                // handles or infer interface implementations / Android lifecycle.
              };
            }
          },ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
      }
    }
    if(calls.isEmpty())throw new IllegalStateException("No Arrow classes in release input");
  }
  boolean source(Key k,String owner,String name) {
    if(name.startsWith("@lambda:")) {
      // javac numbers callbacks by source order. Bind to the enclosing method's
      // emitted body, never infer that a callback was scheduled or delivered.
      String enclosing=name.substring("@lambda:".length());
      if(!enclosing.matches("[A-Za-z][A-Za-z0-9_]*") ||
         !k.name.matches("lambda\\$"+java.util.regex.Pattern.quote(enclosing)+"\\$[0-9]+")) return false;
    } else if(name.startsWith("@ktlambda:")) {
      // Kotlin IR 2.x emits <enclosing>$lambda$N, or a nested $lambda$N chain.
      // Restrict the selector to this exact method and numbered bodies. As with
      // javac, a scheduler/queue does not establish execution of the callback.
      String enclosing=name.substring("@ktlambda:".length());
      if(!enclosing.matches("[A-Za-z][A-Za-z0-9_]*") ||
         !k.name.matches(java.util.regex.Pattern.quote(enclosing)+"(?:\\$lambda\\$[0-9]+)+"))return false;
    } else if(name.startsWith("@ktlocal:")) {
      // A named nested Kotlin local function (e.g. start$refresh), plus only its emitted numbered bodies.
      // Do not cross into another method, a different local function, or arbitrary class-level helpers.
      String[] names=name.substring("@ktlocal:".length()).split(":",-1);
      if(names.length!=2 || !names[0].matches("[A-Za-z][A-Za-z0-9_]*") || !names[1].matches("[A-Za-z][A-Za-z0-9_]*") ||
         !k.name.matches(java.util.regex.Pattern.quote(names[0]+"$"+names[1])+"(?:\\$lambda\\$[0-9]+)+"))return false;
    } else if(!k.name.equals(name))return false;
    // Expo's typed bridge inlines each AsyncFunction callback. Match only these
    // emitted native invoke bodies, not utility code in an arbitrary class.
    if(owner.equals("@NativeAccountExport"))return k.name.equals("invoke") &&
        k.owner.matches(PKG+"ChatGptPlanModule\\$definition\\$lambda\\$[0-9]+\\$\\$inlined\\$AsyncFunction(?:WithPromise)?\\$[0-9]+");
    if(owner.equals("@NativeVoiceExport"))return k.name.equals("invoke") &&
        k.owner.matches(PKG+"LocalAssistantVoice\\$definition\\$lambda\\$[0-9]+\\$\\$inlined\\$AsyncFunction(?:WithPromise)?\\$[0-9]+");
    if(owner.equals("@RealtimePorts")) return k.owner.startsWith(PKG+"RealtimeVoiceActivity$") &&
        "android/media/AudioDeviceCallback".equals(parents.get(k.owner));
    if(owner.equals("@BuddyRecognition")) return k.owner.startsWith(PKG+"WakeBuddy$") &&
        interfaces.getOrDefault(k.owner,Set.of()).contains("android/speech/RecognitionListener") &&
        k.desc.equals("(Landroid/os/Bundle;)V");
    return k.owner.equals(PKG+owner);
  }
  List<Key> prove(String source,String start,String target,String method,int limit) {
    ArrayDeque<Seen> work=new ArrayDeque<>();Set<Key> seen=new HashSet<>();
    calls.keySet().stream().filter(k->source(k,source,start)).sorted(Comparator.comparing(Key::toString)).forEach(k->work.add(new Seen(k,null,0)));
    while(!work.isEmpty()){
      Seen p=work.remove(); if(!seen.add(p.k))continue;
      // Kotlin's module suffix is a compiler ABI detail, not an alternate method.
      if(p.depth>0 && p.k.owner.equals(PKG+target) &&
          (p.k.name.equals(method)||p.k.name.startsWith(method+"$arrow_phone_guide"))){
        ArrayList<Key> path=new ArrayList<>();for(Seen s=p;s!=null;s=s.from)path.add(s.k);
        Collections.reverse(path);return path;
      }
      if(p.depth<limit)for(Key next:calls.getOrDefault(p.k,Set.of()))
        if(calls.containsKey(next))work.add(new Seen(next,p,p.depth+1));
    }
    return List.of();
  }
  public static void main(String[] args)throws Exception{
    if(args.length!=2)throw new IllegalArgumentException("release-classes.jar rules.tsv");
    var a=new ReleaseBrainPaths();a.load(Path.of(args[0]));
    int verified=0;List<String> missing=new ArrayList<>();Set<String> ids=new HashSet<>();
    for(String row:Files.readAllLines(Path.of(args[1]))){
      if(row.isBlank() || row.startsWith("#"))continue;
      String[] f=row.split("\\t",-1);
      if(f.length!=6||!ids.add(f[0]))throw new IllegalArgumentException("Invalid or duplicate linkage requirement");
      int max=Integer.parseInt(f[5]);if(max<1 || max>8)throw new IllegalArgumentException("Unbounded link search");
      var path=a.prove(f[1],f[2],f[3],f[4],max);
      if(path.isEmpty()){missing.add(f[0]);continue;}
      System.out.println("PASS "+f[0]+" "+path); verified++;
    }
    if(!missing.isEmpty())throw new IllegalStateException("Missing compiled production path: "+String.join(", ",missing));
    if(verified==0)throw new IllegalStateException("No compiled paths tested");
    System.out.println("Verified "+verified+" direct invocation paths in production release input (pre-R8); not Android runtime evidence.");
  }
}
