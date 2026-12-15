import com.intellij.core.*;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.*;
import com.intellij.ide.highlighter.JavaFileType;
import com.sixrr.stockmetrics.classCalculators.WeightedMethodComplexityCalculator;
import com.sixrr.stockmetrics.classMetrics.WeightedMethodComplexityMetric;
import java.nio.file.*;
import java.util.*;

public class Measure extends WeightedMethodComplexityCalculator {
    static final Map<String,Integer> rows = new TreeMap<>();
    Measure(){ super(new WeightedMethodComplexityMetric()); }
    @Override protected void postMetric(PsiClass c,int n){
        if(c.getQualifiedName()!=null)rows.put(c.getQualifiedName(),n);
    }
    public static void main(String[] args) throws Exception {
        var d=Disposer.newDisposable();
        try {
            var env=new JavaCoreApplicationEnvironment(d);
            CoreApplicationEnvironment.registerExtensionPoint(env.getApplication().getExtensionArea(),"com.intellij.metaLanguage",com.intellij.lang.MetaLanguage.class);
            CoreApplicationEnvironment.registerExtensionPoint(env.getApplication().getExtensionArea(),"com.intellij.lang.psiAugmentProvider",com.intellij.psi.augment.PsiAugmentProvider.class);
            var ctx=new JavaCoreProjectEnvironment(d,env);
            var factory=PsiFileFactory.getInstance(ctx.getProject());
            try(var paths=Files.walk(Path.of(args[0]))){
                for(Path p:paths.filter(f->f.toString().endsWith(".java")).toList()){
                    PsiFile f=factory.createFileFromText(p.getFileName().toString(),JavaFileType.INSTANCE,Files.readString(p));
                    if(!(f instanceof PsiJavaFile))throw new Exception("Not java: "+p);
                    f.accept(new Measure().createVisitor());
                }
            }
            System.out.println("Class,WMC");
            rows.forEach((k,v)->System.out.println(k+","+v));
            System.out.println("Total,"+rows.values().stream().mapToInt(i->i).sum());
        } finally {Disposer.dispose(d);}
    }
}
