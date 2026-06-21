import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static String currentDirectory = System.getProperty("user.dir");
    
    // Background Job Management State Tracking
    static class Job {
        int id;
        Process process;
        String command;

        public Job(int id, Process process, String command) {
            this.id = id;
            this.process = process;
            this.command = command;
        }
    }

    static class StreamCopier implements Runnable {
        private final java.io.InputStream in;
        private final java.io.OutputStream out;
        private final boolean closeOut;

        public StreamCopier(java.io.InputStream in, java.io.OutputStream out, boolean closeOut) {
            this.in = in;
            this.out = out;
            this.closeOut = closeOut;
        }

        @Override
        public void run() {
            try {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    out.flush();
                }
            } catch (Exception e) {
                // Ignore stream copy errors
            } finally {
                try {
                    in.close();
                } catch (Exception e) {
                    // Ignore
                }
                if (closeOut) {
                    try {
                        out.close();
                    } catch (Exception e) {
                        // Ignore
                    }
                }
            }
        }
    }

    private static final List<Job> backgroundJobs = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        while (true) {
            // Automatic Reaping: Sweep and report exited processes right before showing prompt
            reapBackgroundJobs();

            System.out.print("$ ");
            String command = sc.nextLine();
            if (command.trim().isEmpty()) {
                continue;
            }
            List<String> parsedArgs = parseCommandLine(command);
            if (parsedArgs.isEmpty()) {
                continue;
            }

            // --- BACKGROUND WORKER DETECTOR ---
            boolean isBackground = false;
            if (!parsedArgs.isEmpty() && parsedArgs.get(parsedArgs.size() - 1).equals("&")) {
                isBackground = true;
                parsedArgs.remove(parsedArgs.size() - 1); // Strip '&' out from arguments
            }

            // --- REDIRECTION DETECTOR ---
            String outputFile = null;
            String redirectOp = null; 
            int redirectIndex = -1;

            for (int i = 0; i < parsedArgs.size(); i++) {
                String arg = parsedArgs.get(i);
                if (arg.equals(">") || arg.equals("1>") || arg.equals(">>") || arg.equals("2>") || arg.equals("1>>") || arg.equals("2>>")) {
                    redirectIndex = i;
                    redirectOp = arg;
                    break;
                }
            }

            if (redirectIndex != -1 && redirectIndex + 1 < parsedArgs.size()) {
                outputFile = parsedArgs.get(redirectIndex + 1);
                parsedArgs = new ArrayList<>(parsedArgs.subList(0, redirectIndex));
            }

            if (parsedArgs.isEmpty()) {
                continue; 
            }

            boolean hasPipeline = false;
            for (String arg : parsedArgs) {
                if (arg.equals("\u0000|")) {
                    hasPipeline = true;
                    break;
                }
            }

            if (hasPipeline) {
                List<List<String>> pipelineCommands = new ArrayList<>();
                List<String> currentCmd = new ArrayList<>();
                for (String arg : parsedArgs) {
                    if (arg.equals("\u0000|")) {
                        if (!currentCmd.isEmpty()) {
                            pipelineCommands.add(currentCmd);
                            currentCmd = new ArrayList<>();
                        }
                    } else {
                        currentCmd.add(arg);
                    }
                }
                if (!currentCmd.isEmpty()) {
                    pipelineCommands.add(currentCmd);
                }
                
                runPipeline(pipelineCommands, command, outputFile, redirectOp, isBackground);
            } else {
                String cmd = parsedArgs.get(0);
                List<String> argsList = parsedArgs.subList(1, parsedArgs.size());

                if (isBuiltin(cmd)) {
                    PrintStream out = System.out;
                    PrintStream err = System.err;
                    FileOutputStream fos = null;
                    PrintStream fileStream = null;

                    if (outputFile != null) {
                        try {
                            File file = new File(outputFile);
                            if (!file.isAbsolute()) {
                                file = new File(currentDirectory, outputFile);
                            }
                            if (file.getParentFile() != null) {
                                file.getParentFile().mkdirs();
                            }

                            boolean append = redirectOp.endsWith(">>");
                            fos = new FileOutputStream(file, append);
                            fileStream = new PrintStream(fos);

                            if (redirectOp.startsWith("2")) {
                                err = fileStream;
                            } else {
                                out = fileStream;
                            }
                        } catch (Exception e) {
                            System.err.println("Shell redirection error: " + e.getMessage());
                            continue;
                        }
                    }

                    try {
                        runBuiltin(cmd, argsList, out, err);
                    } finally {
                        if (fileStream != null) {
                            fileStream.close();
                        }
                    }
                } else {
                    runExternal(cmd, parsedArgs, command, outputFile, redirectOp, isBackground);
                }
            }
        }
    }

    private static List<String> parseCommandLine(String commandLine) {
        List<String> args = new ArrayList<>();
        StringBuilder currentWord = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean wordStarted = false;

        for (int i = 0; i < commandLine.length(); i++) {
            char c = commandLine.charAt(i);
            if (inSingleQuotes) {
                if (c == '\'') {
                    inSingleQuotes = false;
                } else {
                    currentWord.append(c);
                }
                wordStarted = true;
            } else if (inDoubleQuotes) {
                if (c == '\"') {
                    inDoubleQuotes = false;
                } else if (c == '\\') {
                    if (i + 1 < commandLine.length()) {
                        char next = commandLine.charAt(i + 1);
                        if (next == '\\' || next == '\"' || next == '$' || next == '`') {
                            currentWord.append(next);
                            i++;
                        } else {
                            currentWord.append(c);
                        }
                    } else {
                        currentWord.append(c);
                    }
                } else {
                    currentWord.append(c);
                }
                wordStarted = true;
            } else {
                if (c == '\'') {
                    inSingleQuotes = true;
                    wordStarted = true;
                } else if (c == '\"') {
                    inDoubleQuotes = true;
                    wordStarted = true;
                } else if (c == '\\') {
                    if (i + 1 < commandLine.length()) {
                        currentWord.append(commandLine.charAt(i + 1));
                        i++;
                    } else {
                        currentWord.append(c);
                    }
                    wordStarted = true;
                } else if (c == '|') {
                    if (wordStarted) {
                        args.add(currentWord.toString());
                        currentWord.setLength(0);
                    }
                    args.add("\u0000|");
                    wordStarted = false;
                } else if (Character.isWhitespace(c)) {
                    if (wordStarted) {
                        args.add(currentWord.toString());
                        currentWord.setLength(0);
                        wordStarted = false;
                    }
                } else {
                    currentWord.append(c);
                    wordStarted = true;
                }
            }
        }
        if (wordStarted) {
            args.add(currentWord.toString());
        }
        return args;
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("exit") || cmd.equals("echo") || cmd.equals("type") || cmd.equals("pwd") || cmd.equals("cd") || cmd.equals("jobs");
    }

    // Central Reaping Mechanism to evaluate dead processes, report them, and flush table
    private static void reapBackgroundJobs() {
        int totalJobs = backgroundJobs.size();
        List<Job> completedJobs = new ArrayList<>();
        
        for (int i = 0; i < totalJobs; i++) {
            Job job = backgroundJobs.get(i);
            
            char marker = ' ';
            if (i == totalJobs - 1) {
                marker = '+';
            } else if (i == totalJobs - 2) {
                marker = '-';
            }

            if (!job.process.isAlive()) {
                String paddedStatus = String.format("%-24s", "Done");
                
                String cleanCmd = job.command;
                if (cleanCmd.endsWith(" &")) {
                    cleanCmd = cleanCmd.substring(0, cleanCmd.length() - 2);
                } else if (cleanCmd.endsWith("&")) {
                    cleanCmd = cleanCmd.substring(0, cleanCmd.length() - 1);
                }
                
                System.out.println("[" + job.id + "]" + marker + "  " + paddedStatus + cleanCmd.trim());
                completedJobs.add(job);
            }
        }
        backgroundJobs.removeAll(completedJobs);
    }

    private static void runPipeline(List<List<String>> commands, String command, String outputFile, String redirectOp, boolean isBackground) {
        int n = commands.size();
        java.io.PipedOutputStream[] poss = new java.io.PipedOutputStream[n - 1];
        java.io.PipedInputStream[] piss = new java.io.PipedInputStream[n - 1];
        
        try {
            for (int i = 0; i < n - 1; i++) {
                poss[i] = new java.io.PipedOutputStream();
                piss[i] = new java.io.PipedInputStream(poss[i], 65536);
            }
        } catch (Exception e) {
            System.err.println("Shell: failed to create pipes: " + e.getMessage());
            return;
        }
        
        List<Thread> threads = new ArrayList<>();
        List<Process> processes = new ArrayList<>();
        
        for (int i = 0; i < n; i++) {
            List<String> cmdArgs = commands.get(i);
            if (cmdArgs.isEmpty()) {
                continue;
            }
            String cmd = cmdArgs.get(0);
            List<String> argsList = cmdArgs.subList(1, cmdArgs.size());
            
            // Determine input source and output destination
            java.io.InputStream inSource = (i == 0) ? null : piss[i - 1];
            
            java.io.OutputStream outDestination;
            boolean closeOut = false;
            
            if (i < n - 1) {
                outDestination = poss[i];
                closeOut = true;
            } else {
                if (outputFile != null) {
                    try {
                        File file = new File(outputFile);
                        if (!file.isAbsolute()) {
                            file = new File(currentDirectory, outputFile);
                        }
                        if (file.getParentFile() != null) {
                            file.getParentFile().mkdirs();
                        }
                        boolean append = redirectOp.endsWith(">>");
                        outDestination = new FileOutputStream(file, append);
                        closeOut = true;
                    } catch (Exception e) {
                        System.err.println("Shell redirection error: " + e.getMessage());
                        return;
                    }
                } else {
                    outDestination = System.out;
                    closeOut = false;
                }
            }
            
            if (isBuiltin(cmd)) {
                final java.io.OutputStream outDest = outDestination;
                final boolean shouldCloseOut = closeOut;
                final int index = i;
                Thread t = new Thread(() -> {
                    try {
                        PrintStream outStream = new PrintStream(outDest);
                        PrintStream errStream = System.err;
                        if (index == n - 1 && outputFile != null && redirectOp.startsWith("2")) {
                            errStream = outStream;
                        }
                        runBuiltin(cmd, argsList, outStream, errStream);
                        outStream.flush();
                    } finally {
                        if (shouldCloseOut) {
                            try {
                                outDest.close();
                            } catch (Exception e) {
                                // Ignore
                            }
                        }
                    }
                });
                threads.add(t);
                t.start();
            } else {
                // External command
                File exe = getExecutable(cmd);
                if (exe == null) {
                    System.out.println(cmd + ": command not found");
                    // Close streams to unblock other commands in pipeline
                    if (inSource != null) {
                        try { inSource.close(); } catch (Exception e) {}
                    }
                    if (closeOut) {
                        try { outDestination.close(); } catch (Exception e) {}
                    }
                    return;
                }
                
                try {
                    ProcessBuilder pb = new ProcessBuilder(cmdArgs);
                    pb.directory(new File(currentDirectory));
                    
                    // Input redirection logic
                    if (i == 0) {
                        if (isBackground) {
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                        } else {
                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        }
                    } else {
                        pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                    }
                    
                    // Output/Error redirection logic
                    if (i == n - 1) {
                        if (outputFile != null) {
                            File file = new File(outputFile);
                            if (!file.isAbsolute()) {
                                file = new File(currentDirectory, outputFile);
                            }
                            if (file.getParentFile() != null) {
                                file.getParentFile().mkdirs();
                            }
                            ProcessBuilder.Redirect fileRedirect = redirectOp.endsWith(">>") 
                                ? ProcessBuilder.Redirect.appendTo(file) 
                                : ProcessBuilder.Redirect.to(file);
                                
                            if (redirectOp.startsWith("2")) {
                                pb.redirectError(fileRedirect);
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            } else {
                                pb.redirectOutput(fileRedirect);
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }
                    
                    Process p = pb.start();
                    processes.add(p);
                    
                    // If reading input from a pipe, start a copier thread
                    if (i > 0 && inSource != null) {
                        Thread inThread = new Thread(new StreamCopier(inSource, p.getOutputStream(), true));
                        threads.add(inThread);
                        inThread.start();
                    }
                    
                    // If writing output to a pipe, start a copier thread
                    if (i < n - 1) {
                        Thread outThread = new Thread(new StreamCopier(p.getInputStream(), outDestination, closeOut));
                        threads.add(outThread);
                        outThread.start();
                    }
                } catch (Exception e) {
                    System.err.println("Shell: failed to start process: " + e.getMessage());
                }
            }
        }
        
        if (!isBackground) {
            // Foreground pipeline: wait for all external processes to finish
            for (Process p : processes) {
                try {
                    p.waitFor();
                } catch (Exception e) {
                    // Ignore
                }
            }
            // Wait for all copier and builtin threads to finish
            for (Thread t : threads) {
                try {
                    t.join();
                } catch (Exception e) {
                    // Ignore
                }
            }
        } else {
            // Background pipeline: track the last process or keep it in background
            if (!processes.isEmpty()) {
                Process lastProcess = processes.get(processes.size() - 1);
                
                int jobId = 1;
                while (true) {
                    boolean used = false;
                    for (Job j : backgroundJobs) {
                        if (j.id == jobId) {
                            used = true;
                            break;
                        }
                    }
                    if (!used) {
                        break;
                    }
                    jobId++;
                }
                
                String formattedCmd = command.trim();
                if (!formattedCmd.endsWith("&")) {
                    formattedCmd += " &";
                }
                
                backgroundJobs.add(new Job(jobId, lastProcess, formattedCmd));
                System.out.println("[" + jobId + "] " + lastProcess.pid());
            }
        }
    }

    private static void runBuiltin(String cmd, List<String> argsList, PrintStream out, PrintStream err) {
        try {
            switch (cmd) {
                case "exit":
                    int exitCode = 0;
                    if (!argsList.isEmpty()) {
                        try {
                            exitCode = Integer.parseInt(argsList.get(0));
                        } catch (NumberFormatException e) {
                            // Keep default 0
                        }
                    }
                    System.exit(exitCode);
                    break;
                case "echo":
                    out.println(String.join(" ", argsList));
                    break;
                case "type":
                    if (!argsList.isEmpty()) {
                        handleType(argsList.get(0), out, err);
                    }
                    break;
                case "pwd":
                    out.println(currentDirectory);
                    break;
                case "cd":
                    String targetPath = argsList.isEmpty() ? "" : argsList.get(0);
                    runCd(targetPath, out, err);
                    break;
                case "jobs":
                    int totalJobs = backgroundJobs.size();
                    List<Job> completedJobs = new ArrayList<>();
                    for (int i = 0; i < totalJobs; i++) {
                        Job job = backgroundJobs.get(i);
                        char marker = ' ';
                        if (i == totalJobs - 1) {
                            marker = '+';
                        } else if (i == totalJobs - 2) {
                            marker = '-';
                        }
                        
                        if (job.process.isAlive()) {
                            String paddedStatus = String.format("%-24s", "Running");
                            out.println("[" + job.id + "]" + marker + "  " + paddedStatus + job.command);
                        } else {
                            String paddedStatus = String.format("%-24s", "Done");
                            String cleanCmd = job.command;
                            if (cleanCmd.endsWith(" &")) {
                                cleanCmd = cleanCmd.substring(0, cleanCmd.length() - 2);
                            } else if (cleanCmd.endsWith("&")) {
                                cleanCmd = cleanCmd.substring(0, cleanCmd.length() - 1);
                            }
                            out.println("[" + job.id + "]" + marker + "  " + paddedStatus + cleanCmd.trim());
                            completedJobs.add(job);
                        }
                    }
                    backgroundJobs.removeAll(completedJobs);
                    break;
            }
        } catch (Exception e) {
            // Ignore builtin exceptions
        }
    }

    private static void runCd(String arg, PrintStream out, PrintStream err) {
        File targetDir;
        if (arg.isEmpty() || arg.equals("~")) {
            String home = System.getenv("HOME");
            if (home == null) {
                return;
            }
            targetDir = new File(home);
        } else if (arg.startsWith("/")) {
            targetDir = new File(arg);
        } else {
            targetDir = new File(currentDirectory, arg);
        }

        if (targetDir.exists() && targetDir.isDirectory()) {
            try {
                currentDirectory = targetDir.getCanonicalPath();
            } catch (Exception e) {
                // Keep directory unchanged
            }
        } else {
            out.println("cd: " + arg + ": No such file or directory");
        }
    }

    private static void handleType(String arg, PrintStream out, PrintStream err) {
        if (isBuiltin(arg)) {
            out.println(arg + " is a shell builtin");
        } else {
            File exe = getExecutable(arg);
            if (exe != null) {
                out.println(arg + " is " + exe.getAbsolutePath());
            } else {
                out.println(arg + ": not found");
            }
        }
    }

    private static void runExternal(String cmd, List<String> parsedArgs, String command, String outputFile, String redirectOp, boolean isBackground) {
        File exe = getExecutable(cmd);
        if (exe != null) {
            try {
                ProcessBuilder pb = new ProcessBuilder(parsedArgs);
                pb.directory(new File(currentDirectory));

                if (outputFile != null) {
                    File file = new File(outputFile);
                    if (!file.isAbsolute()) {
                        file = new File(currentDirectory, outputFile);
                    }
                    if (file.getParentFile() != null) {
                        file.getParentFile().mkdirs();
                    }

                    ProcessBuilder.Redirect fileRedirect = redirectOp.endsWith(">>") 
                        ? ProcessBuilder.Redirect.appendTo(file) 
                        : ProcessBuilder.Redirect.to(file);

                    if (redirectOp.startsWith("2")) {
                        pb.redirectError(fileRedirect);
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    } else {
                        pb.redirectOutput(fileRedirect);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }
                    
                    if (isBackground) {
                        pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                    } else {
                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    }
                } else {
                    pb.inheritIO();
                }

                Process process = pb.start();
                
                if (isBackground) {
                    // Job ID Assignment Strategy (Smallest Unused Positive Integer Recycling Engine)
                    int jobId = 1;
                    while (true) {
                        boolean used = false;
                        for (Job j : backgroundJobs) {
                            if (j.id == jobId) {
                                used = true;
                                break;
                            }
                        }
                        if (!used) {
                            break;
                        }
                        jobId++;
                    }

                    String formattedCmd = command.trim();
                    if (!formattedCmd.endsWith("&")) {
                        formattedCmd += " &";
                    }

                    backgroundJobs.add(new Job(jobId, process, formattedCmd));
                    System.out.println("[" + jobId + "] " + process.pid());
                } else {
                    process.waitFor();
                }
            } catch (Exception e) {
                // Ignore process exceptions
            }
        } else {
            System.out.println(command + ": command not found");
        }
    }

    private static File getExecutable(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        String[] dirs = pathEnv.split(File.pathSeparator);
        for (String dir : dirs) {
            File f = new File(dir, command);
            if (f.isFile() && f.canExecute()) {
                return f;
            }
        }
        return null;
    }
}