export CLASSPATH=/usr/local/lib/antlr-*-complete.jar

ANTLR = java -jar /usr/local/lib/antlr-*-complete.jar -listener -visitor -long-messages
JAVAC = javac -g
JAVA = java
FILEPATH ?= ./input.sysy
OUTPATH = ./out/output.ll

PFILE = $(shell find . -name "SysYParser.g4")
LFILE = $(shell find . -name "SysYLexer.g4")
JAVAFILE = $(shell find . -name "*.java")
ANTLRPATH = $(shell find /usr/local/lib -name "antlr-*-complete.jar")
LLVM_JARS = $(shell find /usr/local/lib \
    -name "llvm-*.jar" -o \
    -name "javacpp-*.jar" -o \
    -name "llvm4j-*-SNAPSHOT.jar" -o \
    -name "kotlin-stdlib-*.jar" | tr '\n' ':')

compile: antlr
	mkdir -p classes
	$(JAVAC) -classpath $(ANTLRPATH):$(LLVM_JARS) $(JAVAFILE) -d classes

run: compile
	$(JAVA) -classpath ./classes:$(ANTLRPATH):$(LLVM_JARS) Main $(FILEPATH) $(OUTPATH)

antlr: $(LFILE) $(PFILE)
	$(ANTLR) $(PFILE) $(LFILE)

clean:
	rm -f src/*.tokens
	rm -f src/*.interp
	rm -f src/SysYLexer.java src/SysYParser.java src/SysYParserBaseListener.java src/SysYParserBaseVisitor.java src/SysYParserListener.java src/SysYParserVisitor.java
	rm -rf classes
	rm -rf out
	rm -rf src/.antlr

.PHONY: compile antlr run clean
