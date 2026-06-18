import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    private static String currentDirectory = System.getProperty("user.dir");

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            String command = sc.nextLine();
            if (command.trim().isEmpty()) {
                continue;
            }
            List<String> parsedArgs = parseCommandLine(command);
            if (parsedArgs.isEmpty()) {
                continue;
            }

            String outputFile = null;
            int redirectIndex = -1;

            for (int i = 0; i < parsedArgs.size(); i++) {
                String arg = parsedArgs.get(i);
                if (arg.equals(">") || arg.equals("1>")) {
                    redirectIndex = i;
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

            String cmd = parsedArgs.get(0);
            List<String> argsList = parsedArgs.subList(1, parsedArgs.size());

            if (isBuiltin(cmd)) {
                runBuiltin(cmd, argsList, outputFile);
            } else {
                runExternal(cmd, parsedArgs, command, outputFile);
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
        return cmd.equals("exit") || cmd.equals("echo") || cmd.equals("type") || cmd.equals("pwd") || cmd.equals("cd");
    }

    private static void runBuiltin(String cmd, List<String> argsList, String outputFile) {
        PrintStream originalOut = System.out;
        PrintStream outStream = System.out;
        FileOutputStream fos = null;

        if (outputFile != null) {
            try {
                File file = new File(outputFile);
                if (!file.isAbsolute()) {
                    file = new File(currentDirectory, outputFile);
                }

                if (file.getParentFile() != null) {
                    file.getParentFile().mkdirs();
                }
                fos = new FileOutputStream(file);
                outStream = new PrintStream(fos);
                System.setOut(outStream); 
            } catch (Exception e) {
                System.err.println("Shell error handling redirection: " + e.getMessage());
                return;
            }
        }

        try {
            switch (cmd) {
                case "exit":
                    int exitCode = 0;
                    if (!argsList.isEmpty()) {
                        try {
                            exitCode = Integer.parseInt(argsList.get(0));
                        } catch (NumberFormatException e) {
                            // Default to 0
                        }
                    }
                    System.exit(exitCode);
                    break;
                case "echo":
                    System.out.println(String.join(" ", argsList));
                    break;
                case "type":
                    if (!argsList.isEmpty()) {
                        handleType(argsList.get(0));
                    }
                    break;
                case "pwd":
                    System.out.println(currentDirectory);
                    break;
                case "cd":
                    String targetPath = argsList.isEmpty() ? "" : argsList.get(0);
                    runCd(targetPath);
                    break;
            }
        } finally {
            // ALWAYS restore System.out and close streams
            if (outputFile != null) {
                System.setOut(originalOut);
                if (outStream != null) outStream.close();
            }
        }
    }

    private static void runCd(String arg) {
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
                // Keep current directory unchanged
            }
        } else {
            System.out.println("cd: " + arg + ": No such file or directory");
        }
    }

    private static void handleType(String arg) {
        if (isBuiltin(arg)) {
            System.out.println(arg + " is a shell builtin");
        } else {
            File exe = getExecutable(arg);
            if (exe != null) {
                System.out.println(arg + " is " + exe.getAbsolutePath());
            } else {
                System.out.println(arg + ": not found");
            }
        }
    }

    private static void runExternal(String cmd, List<String> parsedArgs, String command, String outputFile) {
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
                    
                    pb.redirectOutput(file);
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                } else {
                    pb.inheritIO();
                }

                Process process = pb.start();
                process.waitFor();
            } catch (Exception e) {
                // Ignore execution failures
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