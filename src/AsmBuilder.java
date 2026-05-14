import org.bytedeco.llvm.LLVM.*;

import java.io.FileWriter;
import java.io.IOException;
import java.util.*;

import static org.bytedeco.llvm.global.LLVM.*;

public class AsmBuilder {
    private final StringBuilder asm = new StringBuilder();

    private LinearScanRegisterAllocator currentAllocator;

    private boolean currentIsMain = false;
    private int stackSize = 0;

    public AsmBuilder() {}

    public void build(LLVMModuleRef module) {
        for (LLVMValueRef global = LLVMGetFirstGlobal(module);
             global != null; global = LLVMGetNextGlobal(global)) {
            buildGlobal(global);
        }

        asm.append("  .text\n");
        for (LLVMValueRef function = LLVMGetFirstFunction(module);
             function != null; function = LLVMGetNextFunction(function)) {
            buildFunction(function);
        }
    }

    public void emit(String outputPath) throws IOException {
        try (FileWriter fileWriter = new FileWriter(outputPath)) {
            fileWriter.write(asm.toString());
        }
    }

    // 全局变量
    private void buildGlobal(LLVMValueRef global) {
        String name = LLVMGetValueName(global).getString();
        LLVMValueRef init = LLVMGetInitializer(global);
        long initVal = 0;
        if (LLVMIsAConstantInt(init) != null) initVal = LLVMConstIntGetSExtValue(init);

        asm.append("  .data\n");
        asm.append(name).append(":\n");
        asm.append("  .word ").append(initVal).append("\n\n");
    }

    // 函数
    private void buildFunction(LLVMValueRef function) {
        String name = LLVMGetValueName(function).getString();
        currentIsMain = name.equals("main");

        currentAllocator = new LinearScanRegisterAllocator(function);
        stackSize = currentAllocator.getStackSize();

        if (currentIsMain) asm.append("  .globl ").append(name).append("\n");
        asm.append(name).append(":\n");

        if (stackSize > 0) asm.append("  addi sp, sp, -").append(stackSize).append("\n");
        else asm.append("  addi sp, sp, 0\n");

        for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
             basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {
            buildBasicBlock(basicBlock);
        }
    }

    // 基本块
    private void buildBasicBlock(LLVMBasicBlockRef basicBlock) {
        String name = LLVMGetBasicBlockName(basicBlock).getString();
        asm.append(name).append(":\n");

        for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
             instruction != null; instruction = LLVMGetNextInstruction(instruction)) {
            buildInstruction(instruction);
        }
    }

    // 指令
    private void buildInstruction(LLVMValueRef instruction) {
        int opcode = LLVMGetInstructionOpcode(instruction);
        switch (opcode) {
            case LLVMRet: {
                LLVMValueRef retVal = LLVMGetOperand(instruction, 0);
                if (LLVMIsAConstantInt(retVal) != null) { // 常量
                    long val = LLVMConstIntGetSExtValue(retVal);
                    asm.append("  li a0, ").append(val).append("\n");
                } else { // 虚拟寄存器
                    String allocation = currentAllocator.getAllocation(retVal);
                    if (allocation.endsWith("(sp)"))
                        asm.append("  lw a0, ").append(allocation).append("\n");
                    else asm.append("  mv a0, ").append(allocation).append("\n");
                }

                asm.append("  addi sp, sp, ").append(stackSize).append("\n");

                if (currentIsMain) {
                    asm.append("  li a7, 93\n");
                    asm.append("  ecall\n");
                }
                break;
            }

            case LLVMAlloca:
                break;

            case LLVMStore: {
                LLVMValueRef value = LLVMGetOperand(instruction, 0);
                LLVMValueRef ptr   = LLVMGetOperand(instruction, 1);

                String srcReg;
                if (LLVMIsAConstantInt(value) != null) { // 常量
                    long val = LLVMConstIntGetSExtValue(value);
                    asm.append("  li t0, ").append(val).append("\n");
                    srcReg = "t0";
                } else { // 虚拟寄存器
                    String valLoc = currentAllocator.getAllocation(value);
                    if (valLoc.endsWith("(sp)")) {
                        asm.append("  lw t0, ").append(valLoc).append("\n");
                        srcReg = "t0";
                    } else srcReg = valLoc;
                }

                if (LLVMIsAGlobalVariable(ptr) != null) { // 全局变量
                    String name = LLVMGetValueName(ptr).getString();
                    asm.append("  la t1, ").append(name).append("\n");
                    asm.append("  sw ").append(srcReg).append(", 0(t1)\n");
                } else { // 局部变量
                    String ptrLoc = currentAllocator.getAllocation(ptr);
                    if (ptrLoc.endsWith("(sp)"))
                        asm.append("  sw ").append(srcReg).append(", ").append(ptrLoc).append("\n");
                    else asm.append("  mv ").append(ptrLoc).append(", ").append(srcReg).append("\n");
                }
                break;
            }

            case LLVMLoad: {
                LLVMValueRef ptr = LLVMGetOperand(instruction, 0);

                String srcLoc;
                if (LLVMIsAGlobalVariable(ptr) != null) { // 全局变量
                    String name = LLVMGetValueName(ptr).getString();
                    asm.append("  la t1, ").append(name).append("\n");
                    asm.append("  lw t0, 0(t1)\n");
                    srcLoc = "t0";
                } else { // 局部变量
                    String ptrLoc = currentAllocator.getAllocation(ptr);
                    if (ptrLoc.endsWith("(sp)")) {
                        asm.append("  lw t0, ").append(ptrLoc).append("\n");
                        srcLoc = "t0";
                    } else srcLoc = ptrLoc;
                }

                String destLoc = currentAllocator.getAllocation(instruction);
                if (destLoc.endsWith("(sp)"))
                    asm.append("  sw t0, ").append(destLoc).append("\n");
                else asm.append("  mv ").append(destLoc).append(", ").append(srcLoc).append("\n");
                break;
            }

            case LLVMAdd:
            case LLVMSub:
            case LLVMMul:
            case LLVMSDiv:
            case LLVMSRem: {
                LLVMValueRef lhs = LLVMGetOperand(instruction, 0);
                LLVMValueRef rhs = LLVMGetOperand(instruction, 1);

                if (LLVMIsAConstantInt(lhs) != null) { // 常数
                    long val = LLVMConstIntGetSExtValue(lhs);
                    asm.append("  li t0, ").append(val).append("\n");
                } else { // 虚拟寄存器
                    String allocation = currentAllocator.getAllocation(lhs);
                    if (allocation.endsWith("(sp)"))
                        asm.append("  lw t0, ").append(allocation).append("\n");
                    else asm.append("  mv t0, ").append(allocation).append("\n");
                }

                if (LLVMIsAConstantInt(rhs) != null) { // 常数
                    long val = LLVMConstIntGetSExtValue(rhs);
                    asm.append("  li t1, ").append(val).append("\n");
                } else { // 虚拟寄存器
                    String allocation = currentAllocator.getAllocation(rhs);
                    if (allocation.endsWith("(sp)"))
                        asm.append("  lw t1, ").append(allocation).append("\n");
                    else asm.append("  mv t1, ").append(allocation).append("\n");
                }

                String op = "";
                switch (opcode) {
                    case LLVMAdd:  op = "add"; break;
                    case LLVMSub:  op = "sub"; break;
                    case LLVMMul:  op = "mul"; break;
                    case LLVMSDiv: op = "div"; break;
                    case LLVMSRem: op = "rem"; break;
                }

                asm.append("  ").append(op).append(" t0, t0, t1\n");

                String destLoc = currentAllocator.getAllocation(instruction);
                if (destLoc.endsWith("(sp)"))
                    asm.append("  sw t0, ").append(destLoc).append("\n");
                else asm.append("  mv ").append(destLoc).append(", t0\n");
                break;
            }

            case LLVMICmp: {
                LLVMValueRef lhs = LLVMGetOperand(instruction, 0);
                LLVMValueRef rhs = LLVMGetOperand(instruction, 1);

                if (LLVMIsAConstantInt(lhs) != null) { // 常量
                    long val = LLVMConstIntGetSExtValue(lhs);
                    asm.append("  li t0, ").append(val).append("\n");
                } else { // 虚拟寄存器
                    String alloc = currentAllocator.getAllocation(lhs);
                    if (alloc.endsWith("(sp)"))
                        asm.append("  lw t0, ").append(alloc).append("\n");
                    else asm.append("  mv t0, ").append(alloc).append("\n");
                }

                if (LLVMIsAConstantInt(rhs) != null) { // 常量
                    long val = LLVMConstIntGetSExtValue(rhs);
                    asm.append("  li t1, ").append(val).append("\n");
                } else { // 虚拟寄存器
                    String alloc = currentAllocator.getAllocation(rhs);
                    if (alloc.endsWith("(sp)"))
                        asm.append("  lw t1, ").append(alloc).append("\n");
                    else asm.append("  mv t1, ").append(alloc).append("\n");
                }

                switch (LLVMGetICmpPredicate(instruction)) {
                    case LLVMIntEQ:
                        asm.append("  sub t0, t0, t1\n");
                        asm.append("  sltiu t0, t0, 1\n");
                        break;
                    case LLVMIntNE:
                        asm.append("  sub t0, t0, t1\n");
                        asm.append("  sltu t0, x0, t0\n");
                        break;
                    case LLVMIntSGT:
                        asm.append("  slt t0, t1, t0\n");
                        break;
                    case LLVMIntSGE:
                        asm.append("  slt t0, t0, t1\n");
                        asm.append("  xori t0, t0, 1\n");
                        break;
                    case LLVMIntSLT:
                        asm.append("  slt t0, t0, t1\n");
                        break;
                    case LLVMIntSLE:
                        asm.append("  slt t0, t1, t0\n");
                        asm.append("  xori t0, t0, 1\n");
                        break;
                    case LLVMIntULT:
                        asm.append("  sltu t0, t0, t1\n");
                        break;
                    case LLVMIntULE:
                        asm.append("  sltu t0, t1, t0\n");
                        asm.append("  xori t0, t0, 1\n");
                        break;
                    case LLVMIntUGT:
                        asm.append("  sltu t0, t1, t0\n");
                        break;
                    case LLVMIntUGE:
                        asm.append("  sltu t0, t0, t1\n");
                        asm.append("  xori t0, t0, 1\n");
                        break;
                }

                String destLoc = currentAllocator.getAllocation(instruction);
                if (destLoc.endsWith("(sp)"))
                    asm.append("  sw t0, ").append(destLoc).append("\n");
                else asm.append("  mv ").append(destLoc).append(", t0\n");
                break;
            }

            case LLVMBr: {
                int numOps = LLVMGetNumOperands(instruction);
                if (numOps == 1) { // 无条件跳转
                    LLVMValueRef target = LLVMGetOperand(instruction, 0);
                    String label = LLVMGetValueName(target).getString();
                    asm.append("  j ").append(label).append("\n");
                } else { // 条件跳转
                    LLVMValueRef cond = LLVMGetOperand(instruction, 0);

                    if (LLVMIsAConstantInt(cond) != null) {
                        long val = LLVMConstIntGetSExtValue(cond);
                        asm.append("  li t0, ").append(val).append("\n");
                    } else {
                        String condLoc = currentAllocator.getAllocation(cond);
                        if (condLoc.endsWith("(sp)"))
                            asm.append("  lw t0, ").append(condLoc).append("\n");
                        else asm.append("  mv t0, ").append(condLoc).append("\n");
                    }

                    LLVMValueRef trueBasicBlock = LLVMGetOperand(instruction, 2);
                    LLVMValueRef falseBasicBlock = LLVMGetOperand(instruction, 1);
                    String trueLabel = LLVMGetValueName(trueBasicBlock).getString();
                    String falseLabel = LLVMGetValueName(falseBasicBlock).getString();

                    asm.append("  bnez t0, ").append(trueLabel).append("\n");
                    asm.append("  j ").append(falseLabel).append("\n");
                }
                break;
            }

            case LLVMZExt: {
                LLVMValueRef src = LLVMGetOperand(instruction, 0);
                if (LLVMIsAConstantInt(src) != null) {
                    long val = LLVMConstIntGetSExtValue(src);
                    asm.append("  li t0, ").append(val).append("\n");
                } else {
                    String srcLoc = currentAllocator.getAllocation(src);
                    if (srcLoc.endsWith("(sp)"))
                        asm.append("  lw t0, ").append(srcLoc).append("\n");
                    else asm.append("  mv t0, ").append(srcLoc).append("\n");
                }

                LLVMTypeRef srcType = LLVMTypeOf(src);
                int srcBits = LLVMGetIntTypeWidth(srcType);
                if (srcBits == 1)
                    asm.append("  andi t0, t0, 1\n");
                else if (srcBits < 32) {
                    int shift = 32 - srcBits;
                    asm.append("  slli t0, t0, ").append(shift).append("\n");
                    asm.append("  srli t0, t0, ").append(shift).append("\n");
                }

                String destLoc = currentAllocator.getAllocation(instruction);
                if (destLoc.endsWith("(sp)"))
                    asm.append("  sw t0, ").append(destLoc).append("\n");
                else asm.append("  mv ").append(destLoc).append(", t0\n");
                break;
            }
        }
    }

    // 线性扫描算法
    private static class LinearScanRegisterAllocator {
        private static final List<String> REGISTER_POOL = List.of(
                "t2", "t3", "t4", "t5", "t6",
                "a1", "a2", "a3", "a4", "a5", "a6",
                "s0", "s1", "s2", "s3", "s4", "s5", "s6", "s7", "s8", "s9", "s10", "s11"
        );
        private static final int R = REGISTER_POOL.size();

        private final Map<LLVMValueRef, String> allocation = new HashMap<>();
        private int stackSize = 0;

        private int nextSpOffset = 0;

        public LinearScanRegisterAllocator(LLVMValueRef function) {
            List<LiveInterval> intervals = collectIntervals(function);
            allocate(intervals);
            stackSize = (nextSpOffset + 15) / 16 * 16;
        }

        public String getAllocation(LLVMValueRef value) {
            return allocation.get(value);
        }

        public int getStackSize() {
            return stackSize;
        }

        // 活跃区间
        private static class LiveInterval {
            final LLVMValueRef ref;
            int start;
            int end;
            final Set<LLVMBasicBlockRef> blocks;

            LiveInterval(LLVMValueRef ref, int start, int end, Set<LLVMBasicBlockRef> blocks) {
                this.ref = ref;
                this.start = start;
                this.end = end;
                this.blocks = blocks;
            }
        }

        // 收集活跃区间
        private List<LiveInterval> collectIntervals(LLVMValueRef function) {
            Map<LLVMValueRef, Integer> startMap = new HashMap<>();
            Map<LLVMValueRef, Integer> endMap = new HashMap<>();
            Map<LLVMBasicBlockRef, Integer> blockStart = new HashMap<>();
            Map<LLVMBasicBlockRef, Integer> blockEnd = new HashMap<>();
            Map<LLVMValueRef, Set<LLVMBasicBlockRef>> blocksMap = new HashMap<>();
            int index = 1;

            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                blockStart.put(basicBlock, index);

                for (LLVMValueRef instruction = LLVMGetFirstInstruction(basicBlock);
                     instruction != null; instruction = LLVMGetNextInstruction(instruction)) {

                    int opcode = LLVMGetInstructionOpcode(instruction);
                    int operandNum = LLVMGetNumOperands(instruction);

                    // 使用点
                    for (int i = 0; i < operandNum; i++) {
                        LLVMValueRef operand = LLVMGetOperand(instruction, i);
                        String name = LLVMGetValueName(operand).getString();
                        if (name != null && startMap.containsKey(operand)) {
                            endMap.put(operand, Math.max(endMap.getOrDefault(operand, 0), index));
                            startMap.putIfAbsent(operand, index);
                            blocksMap.get(operand).add(basicBlock);
                        }
                    }

                    // 产生点
                    if (opcode != LLVMStore && opcode != LLVMBr && opcode != LLVMRet) {
                        String name = LLVMGetValueName(instruction).getString();
                        if (name != null) {
                            startMap.putIfAbsent(instruction, index);
                            endMap.put(instruction, Math.max(endMap.getOrDefault(instruction, 0), index));
                            blocksMap.computeIfAbsent(instruction, k -> new HashSet<>()).add(basicBlock);
                        }
                    }

                    index++;
                }

                blockEnd.put(basicBlock, index - 1);
            }

            List<LiveInterval> intervals = new ArrayList<>();
            for (Map.Entry<LLVMValueRef, Integer> entry : startMap.entrySet()) {
                LLVMValueRef ref = entry.getKey();
                int start = entry.getValue();
                int end = endMap.getOrDefault(ref, start);
                Set<LLVMBasicBlockRef> blocks = blocksMap.getOrDefault(ref, Collections.emptySet());
                intervals.add(new LiveInterval(ref, start, end, blocks));
            }

            extendForLoops(intervals, function, blockStart, blockEnd);
            intervals.sort(Comparator.comparingInt(i -> i.start));
            return intervals;
        }

        // 拓展活跃区间到循环
        private void extendForLoops(List<LiveInterval> intervals, LLVMValueRef function,
                Map<LLVMBasicBlockRef, Integer> blockStart, Map<LLVMBasicBlockRef, Integer> blockEnd) {

            List<int[]> loopRanges = new ArrayList<>();
            for (LLVMBasicBlockRef basicBlock = LLVMGetFirstBasicBlock(function);
                 basicBlock != null; basicBlock = LLVMGetNextBasicBlock(basicBlock)) {

                LLVMValueRef term = LLVMGetBasicBlockTerminator(basicBlock);
                if (term == null || LLVMGetInstructionOpcode(term) != LLVMBr) continue;
                int numOps = LLVMGetNumOperands(term);

                for (int i = 0; i < numOps; i++) {
                    LLVMValueRef operand = LLVMGetOperand(term, i);

                    if (LLVMIsABasicBlock(operand) != null) {
                        LLVMBasicBlockRef target = LLVMValueAsBasicBlock(operand);

                        if (blockStart.containsKey(target) && blockStart.containsKey(basicBlock)) {
                            if (blockStart.get(target) <= blockStart.get(basicBlock)) {
                                int loopStart = blockStart.get(target);
                                int loopEnd = blockEnd.get(basicBlock);
                                loopRanges.add(new int[]{loopStart, loopEnd});
                            }
                        }
                    }
                }
            }

            if (loopRanges.isEmpty()) return;

            for (LiveInterval interval : intervals) {
                if (interval.blocks.size() <= 1) continue;
                for (int[] range : loopRanges) {
                    if (interval.start <= range[1] && interval.end >= range[0]) {
                        if (interval.end < range[1]) {
                            interval.end = range[1];
                        }
                    }
                }
            }
        }

        // 分配
        private void allocate(List<LiveInterval> intervals) {
            Deque<String> freeRegs = new ArrayDeque<>(REGISTER_POOL);
            List<LiveInterval> active = new ArrayList<>();
            nextSpOffset = 0;

            for (LiveInterval interval : intervals) {
                // 释放
                expireOldIntervals(active, freeRegs, interval.start);

                if (active.size() < R) { // 尝试分配
                    String reg = freeRegs.pop();
                    allocation.put(interval.ref, reg);
                    active.add(interval);
                    active.sort(Comparator.comparingInt(iv -> iv.end));
                } else { // 溢出
                    spillAtInterval(active, interval);
                }
            }
        }

        // 释放结束区间
        private void expireOldIntervals(List<LiveInterval> active, Deque<String> freeRegs, int currentStart) {
            Iterator<LiveInterval> iterator = active.iterator();
            while (iterator.hasNext()) {
                LiveInterval next = iterator.next();
                if (next.end < currentStart) {
                    String location = allocation.get(next.ref);
                    if (location != null && REGISTER_POOL.contains(location)) {
                        freeRegs.push(location);
                    }
                    iterator.remove();
                } else break;
            }
        }

        // 溢出
        private void spillAtInterval(List<LiveInterval> active, LiveInterval current) {
            LiveInterval spill = active.get(active.size() - 1);
            if (spill.end > current.end) {
                String spilledReg = allocation.get(spill.ref);
                int offset = nextSpOffset;
                allocation.put(spill.ref, offset + "(sp)");
                nextSpOffset += 4;
                allocation.put(current.ref, spilledReg);
                active.remove(spill);
                active.add(current);
                active.sort(Comparator.comparingInt(iv -> iv.end));
            } else {
                int offset = nextSpOffset;
                allocation.put(current.ref, offset + "(sp)");
                nextSpOffset += 4;
            }
        }
    }
}
