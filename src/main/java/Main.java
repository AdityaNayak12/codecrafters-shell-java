import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            String command = sc.nextLine();
            String[] parts = command.trim().split("\\s+");
            if (parts.length > 0 && parts[0].equals("exit")) {
                int exitCode = 0;
                if (parts.length > 1) {
                    try {
                        exitCode = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException e) {
                        // Keep exitCode as 0
                    }
                }
                System.exit(exitCode);
            }
            System.out.println(command + ": " + "command not found");
        }
    }
}
