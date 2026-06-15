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
            else if(command.equals("echo") || command.equals("exit")|| command.equals("type")){
                System.out.println(command + " is a shell builtin");
            }
            else{
                System.out.println(command + ": " + "command not found");
            }
        }
    }
}
