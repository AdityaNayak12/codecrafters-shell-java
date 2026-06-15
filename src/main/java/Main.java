import java.io.File;
import java.util.Scanner;


public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            String command = sc.nextLine();
            if(command.equals("exit")){
                break;
            }
            else if(command.startsWith("echo")){
                System.out.println(command.substring(5));
            }
            else if(command.startsWith("type")){
                String arg = command.substring(5);
                if(arg.equals("echo") || arg.equals("type") || arg.equals("exit")){
                    System.out.println(arg + " is a shell builtin");
                }
                else {
                    String pathEnv = System.getenv("PATH");
                    boolean found = false;
                    if (pathEnv != null) {
                        String[] dirs = pathEnv.split(File.pathSeparator);
                        for (String dir : dirs) {
                            File f = new File(dir, arg);
                            if (f.isFile() && f.canExecute()) {
                                System.out.println(arg + " is " + f.getAbsolutePath());
                                found = true;
                                break;
                            }
                        }
                    }
                    if (!found) {
                        System.out.println(arg + ": not found");
                    }
                }
            }
            else{
                String[] parts = command.trim().split("\\s+");
                if (parts.length > 0 && !parts[0].isEmpty()) {
                    String exeName = parts[0];
                    String pathEnv = System.getenv("PATH");
                    boolean executed = false;
                    if (pathEnv != null) {
                        String[] dirs = pathEnv.split(File.pathSeparator);
                        for (String dir : dirs) {
                            File f = new File(dir, exeName);
                            if (f.isFile() && f.canExecute()) {
                                try {
                                    ProcessBuilder pb = new ProcessBuilder(parts);
                                    pb.inheritIO();
                                    Process process = pb.start();
                                    process.waitFor();
                                    executed = true;
                                } catch (Exception e) {
                                    // Ignore
                                }
                                break;
                            }
                        }
                    }
                    if (!executed) {
                        System.out.println(command + ": " + "command not found");
                    }
                }
            }
        }
    }
}