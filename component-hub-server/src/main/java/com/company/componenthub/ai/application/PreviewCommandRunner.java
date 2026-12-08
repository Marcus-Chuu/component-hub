package com.company.componenthub.ai.application;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * description : 预览依赖打包命令执行器，抽成接口便于替换实现与测试
 */
@FunctionalInterface
public interface PreviewCommandRunner {
    /**
     * description : 执行外部打包命令，标准输入输出全部走文件重定向
     *
     * @param command 命令与参数
     * @param workDirectory 工作目录，依赖解析以此为根
     * @param stdinFile 标准输入内容文件
     * @param stdoutFile 标准输出落盘文件
     * @param stderrFile 标准错误落盘文件
     * @param timeout 超时时长
     * @return 退出码
     * @throws IOException 启动失败或超时
     * @throws InterruptedException 线程被中断
     */
    int run(List<String> command, Path workDirectory, Path stdinFile, Path stdoutFile, Path stderrFile,
            Duration timeout) throws IOException, InterruptedException;

    default int run(List<String> command, Path workDirectory, Path stdinFile, Path stdoutFile, Path stderrFile,
                    Duration timeout, PreviewRuntimeContext runtime) throws IOException, InterruptedException {
        return run(runtime == null ? command : runtime.command(command), workDirectory, stdinFile, stdoutFile, stderrFile, timeout);
    }
}
