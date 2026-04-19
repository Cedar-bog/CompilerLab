import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.util.List;

public class Main {

    public static void main(String[] args) throws IOException {
        // args = new String[]{"./tests/test1.sysy"};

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
        // for (Token token : allTokens) printToken(token);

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
            // parserErrorListener.printErrors();
            return;
        }

        // 代码格式化
        ParserFormatterVisitor parserFormatterVisitor = new ParserFormatterVisitor();
        parserFormatterVisitor.visit(parseTree);
        // parserFormatterVisitor.print();

        //类型检查
        TypeCheckerVisitor typeCheckerVisitor = new TypeCheckerVisitor();
        typeCheckerVisitor.visit(parseTree);
        // if (typeCheckerVisitor.hasError()) typeCheckerVisitor.printErrors();
        // else System.err.println("No semantic errors in the program!");
    }

    private static void printToken(Token token) {
        int type = token.getType();
        String text = token.getText();
        int line = token.getLine();

        // 获取 token 类型的名称
        String tokenName = SysYLexer.VOCABULARY.getSymbolicName(type);
        if (tokenName == null) {
            tokenName = SysYLexer.VOCABULARY.getLiteralName(type);
        }

        // 将整数常量转换为十进制输出
        if (type == SysYLexer.INTEGER_CONST) {
            text = convertToDecimal(text);
        }

        System.err.printf("%s %s at Line %d.%n", tokenName, text, line);
    }

    private static String convertToDecimal(String literal) {
        if (literal.startsWith("0x") || literal.startsWith("0X"))
            return Long.toString(Long.parseUnsignedLong(
                    literal.substring(2), 16)); // 十六进制
        else if (literal.startsWith("0") && literal.length() > 1)
            return Long.toString(Long.parseLong(literal, 8)); // 八进制
        else return literal; // 十进制
    }
}
