## 说明

- 本仓库为南京大学2026年春 ｢编译原理｣ 课程实验作业。
- 此实验用 Java 实现 SysY 语言编译器。

| 模块                        | 说明                                   |
|-----------------------------|----------------------------------------|
| `SysYLexer.g4`              | SysY 词法定义，含词法错误监听          |
| `SysYParser.g4`             | SysY 语法定义，含语法错误监听          |
| `ParserFormatter`           | 遍历语法树，输出结构化的语法树信息     |
| `TypeChecker`               | 作用域、类型、函数调用、数组等语义检查 |
| `LLVMIRGenerator`           | 通过 LLVM Java 绑定生成 LLVM IR        |
| `ConstantPropagation`       | 常量传播                               |
| `UnusedVariableElimination` | 无用变量消除                           |
| `DeadCodeElimination`       | 死代码与不可达分支消除                 |
| `AsmBuilder`                | RISC-V 汇编生成与寄存器分配            |

- 仓库原提交为 Makefile 自动生成，已分阶段整理。
- 课程实验提交框架已移除。