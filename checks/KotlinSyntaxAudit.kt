import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtPsiFactory
import java.io.File
fun main(args: Array<String>) {
    val d = Disposer.newDisposable()
    try {
        val env = KotlinCoreEnvironment.createForProduction(d, CompilerConfiguration(), EnvironmentConfigFiles.JVM_CONFIG_FILES)
        val factory = KtPsiFactory(env.project, false)
        val files = File(args[0]).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        var errors=0
        for(f in files){
            val psi=factory.createFile(f.name,f.readText())
            val list=PsiTreeUtil.collectElementsOfType(psi,PsiErrorElement::class.java)
            for(e in list){println("${f.name}:${psi.text.substring(0,e.textOffset).count{it=='\n'}+1}: ${e.errorDescription}");errors++}
        }
        println("Kotlin syntax: ${files.size} files, $errors errors")
        check(errors==0)
    } finally { Disposer.dispose(d) }
}
