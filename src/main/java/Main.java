import java.io.File;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            String command = sc.nextLine();
            String trimmed = command.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int firstSpace = trimmed.indexOf(' ');
            String cmd = firstSpace == -1 ? trimmed : trimmed.substring(0, firstSpace);
            String arg = firstSpace == -1 ? "" : trimmed.substring(firstSpace).trim();

            if (isBuiltin(cmd)) {
                runBuiltin(cmd, arg);
            } else {
                runExternal(cmd, command);
            }
        }
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("exit") || cmd.equals("echo") || cmd.equals("type") || cmd.equals("pwd");
    }

    private static void runBuiltin(String cmd, String arg) {
        switch (cmd) {
            case "exit":
                int exitCode = 0;
                if (!arg.isEmpty()) {
                    try {
                        exitCode = Integer.parseInt(arg);
                    } catch (NumberFormatException e) {
                        // Default to 0 if parsing fails
                    }
                }
                System.exit(exitCode);
                break;
            case "echo":
                System.out.println(arg);
                break;
            case "type":
                handleType(arg);
                break;
            case "pwd":
                System.out.println(System.getProperty("user.dir"));
                break;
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

    private static void runExternal(String cmd, String command) {
        File exe = getExecutable(cmd);
        if (exe != null) {
            try {
                String[] parts = command.trim().split("\\s+");
                ProcessBuilder pb = new ProcessBuilder(parts);
                pb.inheritIO();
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