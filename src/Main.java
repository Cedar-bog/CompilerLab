import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.util.List;

public class Main {

    public static void main(String[] args) throws IOException {
        // args = new String[]{"./tests/test1.sysy", "./out/output.ll"};

        if (args.length < 2) {
            System.err.println("input and output path is required");
            return;
        }
        String sourcePath = args[0];
        String outputPath = args[1];
        CharStream input = CharStreams.fromFileName(sourcePath);

        // 词法分析器
        SysYLexer sysYLexer = new SysYLexer(input);
        LexerErrorListener lexerErrorListener = new LexerErrorListener();
        sysYLexer.removeErrorListeners();
        sysYLexer.addErrorListener(lexerErrorListener);

        // 词法错误
        List<? extends Token> allTokens = sysYLexer.getAllTokens();
        if (lexerErrorListener.hasErrors()) {
            lexerErrorListener.printErrors();
            return;
        }

        // token信息
        // for (Token token : allTokens) LexerErrorListener.printToken(token);

        sysYLexer.reset();
        CommonTokenStream commonTokenStream = new CommonTokenStream(sysYLexer);

        // 语法分析器
        SysYParser sysYParser = new SysYParser(commonTokenStream);
        ParserErrorListener parserErrorListener = new ParserErrorListener();
        sysYParser.removeErrorListeners();
        sysYParser.addErrorListener(parserErrorListener);

        // 语法错误
        ParseTree parseTree = sysYParser.program();
        if (parserErrorListener.hasErrors()) {
            parserErrorListener.printErrors();
            return;
        }

        // 代码格式化
        ParserFormatter parserFormatter = new ParserFormatter();
        parserFormatter.visit(parseTree);
        // parserFormatterVisitor.print();

        // 类型检查
        TypeChecker typeChecker = new TypeChecker();
        typeChecker.visit(parseTree);
        if (typeChecker.hasError()) {
            typeChecker.printErrors();
            return;
        }// else System.err.println("No semantic errors in the program!");

        // LLVM IR
        LLVMIRGenerator llvmirGenerator = new LLVMIRGenerator(outputPath);
        llvmirGenerator.visit(parseTree);
    }
}
