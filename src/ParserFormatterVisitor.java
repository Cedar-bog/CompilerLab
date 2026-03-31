import java.util.List;

public class ParserFormatterVisitor extends SysYParserBaseVisitor<Void> {
    private final StringBuilder stringBuilder = new StringBuilder();
    private int indentLevel = 0;
    private boolean needNewLine = false;
    private boolean previousSpace = false;

    public void print() {
        System.out.print(stringBuilder);
    }

    private void write(String text) {
        if (needNewLine) {
            stringBuilder.append('\n');
            needNewLine = false;
            if (!text.isEmpty()) {
                stringBuilder.append(" ".repeat(4 * indentLevel));
            }
        }
        if (text.equals(" ") && !previousSpace) {
            stringBuilder.append(" ");
            previousSpace = true;
        } else {
            stringBuilder.append(text);
            previousSpace = false;
        }
    }

    @Override // 声明 decl: constDecl | varDecl;
    public Void visitDecl(SysYParser.DeclContext ctx) {
        visitChildren(ctx);
        needNewLine = true;
        return null;
    }

    @Override // 常量声明 constDecl: CONST bType constDef (COMMA constDef)* SEMICOLON;
    public Void visitConstDecl(SysYParser.ConstDeclContext ctx) {
        write("const");
        write(" ");
        visit(ctx.bType());
        List<SysYParser.ConstDefContext> constDefs = ctx.constDef();
        for (int i = 0; i < constDefs.size(); i++) {
            if (i > 0) {
                write(",");
                write(" ");
            }
            visit(constDefs.get(i));
        }
        write(";");
        return null;
    }

    @Override // 基本类型 bType: INT;
    public Void visitBType(SysYParser.BTypeContext ctx) {
        write("int");
        write(" ");
        return null;
    }

    @Override // 常数定义 constDef: IDENT (L_BRACKT constExp R_BRACKT)* ASSIGN constInitVal;
    public Void visitConstDef(SysYParser.ConstDefContext ctx) {
        write(ctx.IDENT().getText());
        for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
            write("[");
            visit(ctx.constExp(i));
            write("]");
        }
        write(" ");
        write("=");
        write(" ");
        visit(ctx.constInitVal());
        return null;
    }

    @Override // 常量初值 constInitVal: constExp | L_BRACE (constInitVal (COMMA constInitVal)*)? R_BRACE;
    public Void visitConstInitVal(SysYParser.ConstInitValContext ctx) {
        if (ctx.constExp() != null) {
            visit(ctx.constExp());
        }
        else {
            write("{");
            List<SysYParser.ConstInitValContext> initVals = ctx.constInitVal();
            for (int i = 0; i < initVals.size(); i++) {
                if (i > 0) {
                    write(",");
                    write(" ");
                }
                visit(initVals.get(i));
            }
            write("}");
        }
        return null;
    }

    @Override // 变量声明 varDecl: bType varDef (COMMA varDef)* SEMICOLON;
    public Void visitVarDecl(SysYParser.VarDeclContext ctx) {
        visit(ctx.bType());
        List<SysYParser.VarDefContext> varDefs = ctx.varDef();
        for (int i = 0; i < varDefs.size(); i++) {
            if (i > 0) {
                write(",");
                write(" ");
            }
            visit(varDefs.get(i));
        }
        write(";");
        return null;
    }

    @Override // 变量定义 varDef: IDENT (L_BRACKT constExp R_BRACKT)* (ASSIGN initVal)?;
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        write(ctx.IDENT().getText());
        for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
            write("[");
            visit(ctx.constExp(i));
            write("]");
        }
        if (ctx.ASSIGN() != null) {
            write(" ");
            write("=");
            write(" ");
            visit(ctx.initVal());
        }
        return null;
    }

    @Override // 变量初值 initVal: exp | L_BRACE (initVal (COMMA initVal)*)? R_BRACE;
    public Void visitInitVal(SysYParser.InitValContext ctx) {
        if (ctx.exp() != null) {
            visit(ctx.exp());
        }
        else {
            write("{");
            List<SysYParser.InitValContext> initVals = ctx.initVal();
            for (int i = 0; i < initVals.size(); i++) {
                if (i > 0) {
                    write(",");
                    write(" ");
                }
                visit(initVals.get(i));
            }
            write("}");
        }
        return null;
    }

    @Override // 函数定义 funcDef: funcType IDENT L_PAREN (funcFParams)? R_PAREN block;
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        if (stringBuilder.length() > 0) {
            stringBuilder.append('\n');
        }
        visit(ctx.funcType());
        write(ctx.IDENT().getText());
        write("(");
        if (ctx.funcFParams() != null) {
            visit(ctx.funcFParams());
        }
        write(")");
        write(" ");
        visit(ctx.block());
        return null;
    }

    @Override // 函数类型 funcType: VOID | INT;
    public Void visitFuncType(SysYParser.FuncTypeContext ctx) {
        if (ctx.VOID() != null) {
            write("void");
        } else if (ctx.INT() != null) {
            write("int");
        }
        write(" ");
        return null;
    }

    @Override // 函数形参表 funcFParams: funcFParam (COMMA funcFParam)*;
    public Void visitFuncFParams(SysYParser.FuncFParamsContext ctx) {
        List<SysYParser.FuncFParamContext> params = ctx.funcFParam();
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) {
                write(",");
                write(" ");
            }
            visit(params.get(i));
        }
        return null;
    }

    @Override // 函数形参 funcFParam: bType IDENT (L_BRACKT R_BRACKT (L_BRACKT exp R_BRACKT)*)?;
    public Void visitFuncFParam(SysYParser.FuncFParamContext ctx) {
        visit(ctx.bType());
        write(ctx.IDENT().getText());
        if (!ctx.L_BRACKT().isEmpty()) {
            write("[");
            write("]");
            for (int i = 0; i < ctx.exp().size(); i++) {
                write("[");
                visit(ctx.exp(i));
                write("]");
            }
        }
        return null;
    }

    @Override // 语句块 block: L_BRACE (blockItem)* R_BRACE;
    public Void visitBlock(SysYParser.BlockContext ctx) {
        write("{");
        indentLevel++;
        needNewLine = true;
        for (SysYParser.BlockItemContext item : ctx.blockItem()) {
            visit(item);
        }
        indentLevel--;
        needNewLine = true;
        write("}");
        needNewLine = true;
        return null;
    }

    @Override // 语句块项 blockItem: decl | stmt;
    public Void visitBlockItem(SysYParser.BlockItemContext ctx) {
        if (ctx.decl() != null) {
            visit(ctx.decl());
        } else if (ctx.stmt() != null) {
            visit(ctx.stmt());
        }
        return null;
    }

    @Override // 语句 stmt:
    public Void visitStmt(SysYParser.StmtContext ctx) {
        // lVal ASSIGN exp SEMICOLON
        if (ctx.lVal() != null && ctx.ASSIGN() != null) {
            visit(ctx.lVal());
            write(" ");
            write("=");
            write(" ");
            visit(ctx.exp());
            write(";");
            needNewLine = true;
            return null;
        }
        // block
        if (ctx.block() != null) {
            visit(ctx.block());
            return null;
        }
        // IF L_PAREN cond R_PAREN stmt (ELSE stmt)?
        if (ctx.IF() != null) {
            write("if");
            write(" ");
            write("(");
            visit(ctx.cond());
            write(")");
            SysYParser.StmtContext thenStmt = ctx.stmt(0);
            boolean thenIsBlock = thenStmt.block() != null;
            if (thenIsBlock) {
                write(" ");
                visit(thenStmt);
            } else {
                needNewLine = true;
                indentLevel++;
                visit(thenStmt);
                indentLevel--;
                needNewLine = true;
            }
            if (ctx.ELSE() != null) {
                SysYParser.StmtContext elseStmt = ctx.stmt(1);
                boolean elseIsBlock = elseStmt.block() != null;
                boolean isElseIf = elseStmt.IF() != null;
                write("else");
                if (isElseIf) {
                    write(" ");
                    visit(elseStmt);
                } else {
                    if (elseIsBlock) {
                        write(" ");
                        visit(elseStmt);
                    } else {
                        needNewLine = true;
                        indentLevel++;
                        visit(elseStmt);
                        indentLevel--;
                        needNewLine = true;
                    }
                }
            }
            return null;
        }
        // WHILE L_PAREN cond R_PAREN stmt
        if (ctx.WHILE() != null) {
            write("while");
            write(" ");
            write("(");
            visit(ctx.cond());
            write(")");
            SysYParser.StmtContext bodyStmt = ctx.stmt(0);
            boolean bodyIsBlock = bodyStmt.block() != null;
            if (bodyIsBlock) {
                write(" ");
                visit(bodyStmt);
            } else {
                needNewLine = true;
                indentLevel++;
                visit(bodyStmt);
                indentLevel--;
                needNewLine = true;
            }
            return null;
        }
        // BREAK SEMICOLON
        if (ctx.BREAK() != null) {
            write("break");
            write(";");
            needNewLine = true;
            return null;
        }
        // CONTINUE SEMICOLON
        if (ctx.CONTINUE() != null) {
            write("continue");
            write(";");
            needNewLine = true;
            return null;
        }
        // RETURN (exp)? SEMICOLON
        if (ctx.RETURN() != null) {
            write("return");
            if (ctx.exp() != null) {
                write(" ");
                visit(ctx.exp());
            }
            write(";");
            needNewLine = true;
            return null;
        }
        // (exp)? SEMICOLON
        if (ctx.SEMICOLON() != null) {
            if (ctx.exp() != null) {
                visit(ctx.exp());
            }
            write(";");
            needNewLine = true;
            return null;
        }
        return null;
    }

    @Override // 表达式 exp:
    public Void visitExp(SysYParser.ExpContext ctx) {
        // IDENT L_PAREN funcRParams? R_PAREN
        if (ctx.IDENT() != null) {
            write(ctx.IDENT().getText());
            write("(");
            if (ctx.funcRParams() != null) {
                visit(ctx.funcRParams());
            }
            write(")");
        }
        // L_PAREN exp R_PAREN
        else if (ctx.L_PAREN() != null) {
            write("(");
            visit(ctx.exp(0));
            write(")");
        }
        // lVal
        else if (ctx.lVal() != null) {
            visit(ctx.lVal());
        }
        // number
        else if (ctx.number() != null) {
            visit(ctx.number());
        }
        // unaryOp exp
        else if (ctx.unaryOp() != null) {
            visit(ctx.unaryOp());
            visit(ctx.exp(0));
        }
        // exp (MUL | DIV | MOD) exp | exp (PLUS | MINUS) exp
        else if (ctx.MUL() != null || ctx.DIV() != null || ctx.MOD() != null ||
                ctx.PLUS() != null || ctx.MINUS() != null) {
            visit(ctx.exp(0));
            write(" ");
            if (ctx.MUL() != null)      write("*");
            else if (ctx.DIV() != null) write("/");
            else if (ctx.MOD() != null) write("%");
            else if (ctx.PLUS() != null) write("+");
            else if (ctx.MINUS() != null) write("-");
            write(" ");
            visit(ctx.exp(1));
        }
        return null;
    }

    @Override // 条件表达式 cond: exp | cond (LT | GT | LE | GE | EQ | NEQ | AND | OR) cond
    public Void visitCond(SysYParser.CondContext ctx) {
        if (ctx.exp() != null) {
            visit(ctx.exp());
        }
        else {
            visit(ctx.cond(0));   // 左操作数
            write(" ");
            // 输出运算符
            if (ctx.LT() != null) write("<");
            else if (ctx.GT() != null) write(">");
            else if (ctx.LE() != null) write("<=");
            else if (ctx.GE() != null) write(">=");
            else if (ctx.EQ() != null) write("==");
            else if (ctx.NEQ() != null) write("!=");
            else if (ctx.AND() != null) write("&&");
            else if (ctx.OR() != null) write("||");
            write(" ");
            visit(ctx.cond(1));   // 右操作数
        }
        return null;
    }

    @Override // 左值表达式 lVal: IDENT (L_BRACKT exp R_BRACKT)*;
    public Void visitLVal(SysYParser.LValContext ctx) {
        write(ctx.IDENT().getText());
        for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
            write("[");
            visit(ctx.exp(i));
            write("]");
        }
        return null;
    }

    @Override // 数值 number: INTEGER_CONST;
    public Void visitNumber(SysYParser.NumberContext ctx) {
        write(ctx.INTEGER_CONST().getText());
        return null;
    }

    @Override // 单目运算符 unaryOp: PLUS | MINUS | NOT;
    public Void visitUnaryOp(SysYParser.UnaryOpContext ctx) {
        if (ctx.PLUS() != null) {
            write("+");
        } else if (ctx.MINUS() != null) {
            write("-");
        } else if (ctx.NOT() != null) {
            write("!");
        }
        return null;
    }

    @Override // 函数实参表 funcRParams: param (COMMA exp)*;
    public Void visitFuncRParams(SysYParser.FuncRParamsContext ctx) {
        visit(ctx.param());
        for (int i = 0; i < ctx.exp().size(); i++) {
            write(",");
            write(" ");
            visit(ctx.exp(i));
        }
        return null;
    }
}
