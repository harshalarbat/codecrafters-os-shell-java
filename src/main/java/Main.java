import java.util.Scanner;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

class RedirectionInfo {
    String[] args;
    String outputFile;
    String errorFile;
    boolean outputAppend;
    boolean errorAppend;
    boolean background;

    RedirectionInfo(String[] args, String outputFile, boolean outputAppend, String errorFile, boolean errorAppend, boolean background) {
        this.args = args;
        this.outputFile = outputFile;
        this.errorFile = errorFile;
        this.outputAppend = outputAppend;
        this.errorAppend = errorAppend;
        this.background = background;
    }
}

public class Main {
    static String currentDir = System.getProperty("user.dir");

    static class Job {
        int id;
        Process process;
        String command;
        boolean done;
        int sequence;

        Job(int id, Process process, String command, int sequence) {
            this.id = id;
            this.process = process;
            this.command = command;
            this.done = false;
            this.sequence = sequence;
        }
    }

    static List<Job> jobs = new ArrayList<>();
    static int globalSequence = 0;

    static int getSmallestAvailableJobId() {
        int id = 1;
        while (true) {
            boolean found = false;
            for (Job j : jobs) {
                if (j.id == id) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return id;
            }
            id++;
        }
    }

    static void reapJobs(boolean forcePrintAll) {
        if (jobs.isEmpty()) return;

        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        jobs.sort((a, b) -> Integer.compare(a.id, b.id));

        int maxSeq = -1;
        int secondMaxSeq = -1;
        for (Job j : jobs) {
            if (j.sequence > maxSeq) {
                secondMaxSeq = maxSeq;
                maxSeq = j.sequence;
            } else if (j.sequence > secondMaxSeq) {
                secondMaxSeq = j.sequence;
            }
        }

        List<Job> toRemove = new ArrayList<>();

        for (Job j : jobs) {
            boolean alive = j.process.isAlive();

            char marker = ' ';
            if (j.sequence == maxSeq) {
                marker = '+';
            } else if (j.sequence == secondMaxSeq) {
                marker = '-';
            }

            if (!alive) {
                String status = "Done";
                String paddedStatus = String.format("%-24s", status);
                System.out.println("[" + j.id + "]" + marker + "  " + paddedStatus + j.command);
                toRemove.add(j);
            } else if (forcePrintAll) {
                String status = "Running";
                String paddedStatus = String.format("%-24s", status);
                System.out.println("[" + j.id + "]" + marker + "  " + paddedStatus + j.command + " &");
            }
        }

        jobs.removeAll(toRemove);
    }

    static boolean tryExecuteBuiltin(String[] args) {
        if (args.length == 0) return false;
        String cmd = args[0];

        if ("exit".equals(cmd)) {
            System.exit(0);
            return true;
        }
        if ("echo".equals(cmd)) {
            String[] echoArgs = java.util.Arrays.copyOfRange(args, 1, args.length);
            System.out.println(String.join(" ", echoArgs));
            return true;
        }
        if ("pwd".equals(cmd)) {
            System.out.println(currentDir);
            return true;
        }
        if ("cd".equals(cmd)) {
            if (args.length < 2) {
                System.out.println("cd: not enough arguments");
                return true;
            }
            String originalPath = args[1];
            String path = originalPath;
            String homeDir = System.getenv("HOME");
            if (homeDir == null || homeDir.isEmpty()) {
                homeDir = System.getProperty("user.home");
            }
            if (path.equals("~")) {
                path = homeDir;
            } else if (path.startsWith("~/")) {
                path = homeDir + path.substring(1);
            }

            File dir = path.startsWith("/") ? new File(path) : new File(currentDir, path);
            try {
                File canonicalDir = dir.getCanonicalFile();
                if (canonicalDir.isDirectory()) {
                    currentDir = canonicalDir.getPath();
                } else {
                    System.out.println("cd: " + originalPath + ": No such file or directory");
                }
            } catch (Exception e) {
                System.out.println("cd: " + originalPath + ": No such file or directory");
            }
            return true;
        }
        if ("type".equals(cmd)) {
            if (args.length > 1) {
                String target = args[1];
                if ("echo".equals(target) || "exit".equals(target) || "type".equals(target) || "pwd".equals(target) || "cd".equals(target) || "jobs".equals(target)) {
                    System.out.println(target + " is a shell builtin");
                } else {
                    String pathEnv = System.getenv("PATH");
                    boolean found = false;
                    if (pathEnv != null && !pathEnv.isEmpty()) {
                        String[] dirs = pathEnv.split(File.pathSeparator);
                        for (String dir : dirs) {
                            if (dir == null || dir.isEmpty()) continue;
                            File f = new File(dir, target);
                            if (f.exists() && f.isFile() && f.canExecute()) {
                                System.out.println(target + " is " + f.getAbsolutePath());
                                found = true;
                                break;
                            }
                        }
                    }
                    if (!found) {
                        System.out.println(target + ": not found");
                    }
                }
            } else {
                System.out.println("type: not found");
            }
            return true;
        }
        if ("jobs".equals(cmd)) {
            reapJobs(true);
            return true;
        }
        return false;
    }

    static RedirectionInfo extractRedirection(String[] tokens) {
        List<String> args = new ArrayList<>();
        String outputFile = null;
        String errorFile = null;
        boolean outputAppend = false;
        boolean errorAppend = false;
        boolean background = false;

        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if ("1>>".equals(token) && i + 1 < tokens.length) {
                outputFile = tokens[i + 1];
                outputAppend = true;
                i++;
            } else if ("2>>".equals(token) && i + 1 < tokens.length) {
                errorFile = tokens[i + 1];
                errorAppend = true;
                i++;
            } else if (">>".equals(token) && i + 1 < tokens.length) {
                outputFile = tokens[i + 1];
                outputAppend = true;
                i++;
            } else if ("2>".equals(token) && i + 1 < tokens.length) {
                errorFile = tokens[i + 1];
                errorAppend = false;
                i++;
            } else if ("1>".equals(token) && i + 1 < tokens.length) {
                outputFile = tokens[i + 1];
                outputAppend = false;
                i++;
            } else if (">".equals(token) && i + 1 < tokens.length) {
                outputFile = tokens[i + 1];
                outputAppend = false;
                i++;
            } else if ("&".equals(token) && i == tokens.length - 1) {
                background = true;
            } else {
                args.add(token);
            }
        }

        return new RedirectionInfo(args.toArray(new String[0]), outputFile, outputAppend, errorFile, errorAppend, background);
    }

    static String[] parseCommand(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '\\' && inDoubleQuotes) {
                if (i + 1 < line.length()) {
                    char next = line.charAt(i + 1);
                    if (next == '"' || next == '$' || next == '\\' || next == '`' || next == '\n') {
                        current.append(next);
                        i++;
                    } else {
                        current.append('\\');
                    }
                } else {
                    current.append('\\');
                }
            } else if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < line.length()) {
                    current.append(line.charAt(i + 1));
                    i++;
                } else {
                    current.append('\\');
                }
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
            } else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
            } else if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current = new StringBuilder();
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens.toArray(new String[0]);
    }

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            reapJobs(false);

            System.out.print("$ ");

            if (!scanner.hasNextLine()) {
                break;
            }
            String line = scanner.nextLine();
            if (line == null) {
                break;
            }

            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }

            String[] parts = parseCommand(line);
            if (parts.length == 0) {
                continue;
            }

            // --- Track and Count Pipeline Operators ---
            List<Integer> pipeIndices = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                if ("|".equals(parts[i])) {
                    pipeIndices.add(i);
                }
            }

            // CASE A: Multi-Stage Pipelines (3 or more commands)
            if (pipeIndices.size() > 1) {
                List<String[]> segments = new ArrayList<>();
                List<String> currentSegment = new ArrayList<>();
                for (String token : parts) {
                    if ("|".equals(token)) {
                        segments.add(currentSegment.toArray(new String[0]));
                        currentSegment = new ArrayList<>();
                    } else {
                        currentSegment.add(token);
                    }
                }
                segments.add(currentSegment.toArray(new String[0]));

                List<ProcessBuilder> pbList = new ArrayList<>();
                List<RedirectionInfo> redirList = new ArrayList<>();

                for (String[] segment : segments) {
                    RedirectionInfo redir = extractRedirection(segment);
                    redirList.add(redir);

                    ProcessBuilder pb = new ProcessBuilder(redir.args);
                    pb.directory(new File(currentDir));

                    // Pipeline commands standard redirection rules
                    pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                    pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);

                    if (redir.errorFile != null) {
                        File errFile = new File(redir.errorFile);
                        if (redir.errorAppend) pb.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                        else pb.redirectError(ProcessBuilder.Redirect.to(errFile));
                    }
                    pbList.add(pb);
                }

                // First command standard input setup
                pbList.get(0).redirectInput(ProcessBuilder.Redirect.INHERIT);

                // Last command standard output configuration
                RedirectionInfo lastRedir = redirList.get(redirList.size() - 1);
                ProcessBuilder lastPb = pbList.get(pbList.size() - 1);
                if (lastRedir.outputFile != null) {
                    File outFile = new File(lastRedir.outputFile);
                    if (lastRedir.outputAppend) lastPb.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                    else lastPb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                } else {
                    lastPb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                }

                try {
                    List<Process> pList = ProcessBuilder.startPipeline(pbList);
                    Process lastProcess = pList.get(pList.size() - 1);

                    if (lastRedir.background) {
                        int id = getSmallestAvailableJobId();
                        List<String> cmdParts = new ArrayList<>();
                        for (RedirectionInfo r : redirList) {
                            cmdParts.add(String.join(" ", r.args));
                        }
                        String baseCommand = String.join(" | ", cmdParts);
                        Job j = new Job(id, lastProcess, baseCommand, ++globalSequence);
                        jobs.add(j);
                        long pid = -1;
                        try { pid = lastProcess.pid(); } catch (Throwable t) {}
                        System.out.println("[" + id + "] " + pid);
                    } else {
                        // Foreground execution waits sequentially for everyone to settle
                        for (Process p : pList) {
                            p.waitFor();
                        }
                    }
                } catch (Exception e) {
                    System.err.println("Pipeline error: " + e.getMessage());
                }
                continue;
            } 
            
            // CASE B: Dual-Command Pipelines (2 commands)
            else if (pipeIndices.size() == 1) {
                int pipeIndex = pipeIndices.get(0);
                String[] parts1 = java.util.Arrays.copyOfRange(parts, 0, pipeIndex);
                String[] parts2 = java.util.Arrays.copyOfRange(parts, pipeIndex + 1, parts.length);

                if (parts1.length > 0 && parts2.length > 0) {
                    RedirectionInfo redir1 = extractRedirection(parts1);
                    RedirectionInfo redir2 = extractRedirection(parts2);

                    if (redir1.args.length > 0 && redir2.args.length > 0) {
                        String cmd1 = redir1.args[0];
                        String cmd2 = redir2.args[0];

                        boolean isBuiltin1 = "echo".equals(cmd1) || "exit".equals(cmd1) || "type".equals(cmd1) || "pwd".equals(cmd1) || "cd".equals(cmd1) || "jobs".equals(cmd1);
                        boolean isBuiltin2 = "echo".equals(cmd2) || "exit".equals(cmd2) || "type".equals(cmd2) || "pwd".equals(cmd2) || "cd".equals(cmd2) || "jobs".equals(cmd2);

                        PrintStream originalOut = System.out;
                        PrintStream originalErr = System.err;

                        try {
                            if (!isBuiltin1 && !isBuiltin2) {
                                ProcessBuilder pb1 = new ProcessBuilder(redir1.args);
                                ProcessBuilder pb2 = new ProcessBuilder(redir2.args);

                                pb1.directory(new File(currentDir));
                                pb2.directory(new File(currentDir));

                                pb1.redirectInput(ProcessBuilder.Redirect.INHERIT);
                                if (redir1.errorFile != null) {
                                    File errFile = new File(redir1.errorFile);
                                    if (redir1.errorAppend) pb1.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                                    else pb1.redirectError(ProcessBuilder.Redirect.to(errFile));
                                } else {
                                    pb1.redirectError(ProcessBuilder.Redirect.INHERIT);
                                }

                                if (redir2.outputFile != null) {
                                    File outFile = new File(redir2.outputFile);
                                    if (redir2.outputAppend) pb2.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                                    else pb2.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                                } else {
                                    pb2.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                }

                                if (redir2.errorFile != null) {
                                    File errFile = new File(redir2.errorFile);
                                    if (redir2.errorAppend) pb2.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                                    else pb2.redirectError(ProcessBuilder.Redirect.to(errFile));
                                } else {
                                    pb2.redirectError(ProcessBuilder.Redirect.INHERIT);
                                }

                                List<ProcessBuilder> builders = new ArrayList<>();
                                builders.add(pb1);
                                builders.add(pb2);

                                List<Process> pList = ProcessBuilder.startPipeline(builders);

                                if (redir2.background) {
                                    int id = getSmallestAvailableJobId();
                                    String baseCommand = String.join(" ", redir1.args) + " | " + String.join(" ", redir2.args);
                                    Job j = new Job(id, pList.get(pList.size() - 1), baseCommand, ++globalSequence);
                                    jobs.add(j);
                                    long pid = -1;
                                    try { pid = pList.get(pList.size() - 1).pid(); } catch (Throwable t) {}
                                    System.out.println("[" + id + "] " + pid);
                                } else {
                                    pList.get(pList.size() - 1).waitFor();
                                }

                            } else if (isBuiltin1 && !isBuiltin2) {
                                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                                PrintStream ps = new PrintStream(baos);
                                System.setOut(ps);

                                tryExecuteBuiltin(redir1.args);

                                System.setOut(originalOut);
                                ps.close();
                                byte[] builtinOutput = baos.toByteArray();

                                ProcessBuilder pb2 = new ProcessBuilder(redir2.args);
                                pb2.directory(new File(currentDir));
                                pb2.redirectInput(ProcessBuilder.Redirect.PIPE);

                                if (redir2.outputFile != null) {
                                    File outFile = new File(redir2.outputFile);
                                    if (redir2.outputAppend) pb2.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                                    else pb2.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                                } else {
                                    pb2.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                }

                                if (redir2.errorFile != null) {
                                    File errFile = new File(redir2.errorFile);
                                    if (redir2.errorAppend) pb2.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                                    else pb2.redirectError(ProcessBuilder.Redirect.to(errFile));
                                } else {
                                    pb2.redirectError(ProcessBuilder.Redirect.INHERIT);
                                }

                                Process p2 = pb2.start();

                                try (java.io.OutputStream os = p2.getOutputStream()) {
                                    os.write(builtinOutput);
                                    os.flush();
                                }

                                if (redir2.background) {
                                    int id = getSmallestAvailableJobId();
                                    String baseCommand = String.join(" ", redir1.args) + " | " + String.join(" ", redir2.args);
                                    Job j = new Job(id, p2, baseCommand, ++globalSequence);
                                    jobs.add(j);
                                    long pid = -1;
                                    try { pid = p2.pid(); } catch (Throwable t) {}
                                    System.out.println("[" + id + "] " + pid);
                                } else {
                                    p2.waitFor();
                                }

                            } else if (!isBuiltin1 && isBuiltin2) {
                                ProcessBuilder pb1 = new ProcessBuilder(redir1.args);
                                pb1.directory(new File(currentDir));
                                pb1.redirectInput(ProcessBuilder.Redirect.INHERIT);
                                pb1.redirectOutput(ProcessBuilder.Redirect.PIPE);

                                if (redir1.errorFile != null) {
                                    File errFile = new File(redir1.errorFile);
                                    if (redir1.errorAppend) pb1.redirectError(ProcessBuilder.Redirect.appendTo(errFile));
                                    else pb1.redirectError(ProcessBuilder.Redirect.to(errFile));
                                } else {
                                    pb1.redirectError(ProcessBuilder.Redirect.INHERIT);
                                }

                                Process p1 = pb1.start();

                                try (java.io.InputStream is = p1.getInputStream()) {
                                    is.readAllBytes();
                                }
                                p1.waitFor();

                                PrintStream newOut = null;
                                PrintStream newErr = null;
                                if (redir2.outputFile != null) {
                                    File outFile = new File(redir2.outputFile);
                                    newOut = new PrintStream(new FileOutputStream(outFile, redir2.outputAppend));
                                    System.setOut(newOut);
                                }
                                if (redir2.errorFile != null) {
                                    File errFile = new File(redir2.errorFile);
                                    newErr = new PrintStream(new FileOutputStream(errFile, redir2.errorAppend));
                                    System.setErr(newErr);
                                }

                                tryExecuteBuiltin(redir2.args);

                                if (newOut != null) newOut.close();
                                if (newErr != null) newErr.close();

                            } else {
                                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                                PrintStream ps = new PrintStream(baos);
                                System.setOut(ps);

                                tryExecuteBuiltin(redir1.args);

                                System.setOut(originalOut);
                                ps.close();

                                PrintStream newOut = null;
                                PrintStream newErr = null;
                                if (redir2.outputFile != null) {
                                    File outFile = new File(redir2.outputFile);
                                    newOut = new PrintStream(new FileOutputStream(outFile, redir2.outputAppend));
                                    System.setOut(newOut);
                                }
                                if (redir2.errorFile != null) {
                                    File errFile = new File(redir2.errorFile);
                                    newErr = new PrintStream(new FileOutputStream(errFile, redir2.errorAppend));
                                    System.setErr(newErr);
                                }

                                tryExecuteBuiltin(redir2.args);

                                if (newOut != null) newOut.close();
                                if (newErr != null) newErr.close();
                            }
                        } finally {
                            System.setOut(originalOut);
                            System.setErr(originalErr);
                        }
                        continue;
                    }
                }
            }

            // --- Handle Non-Pipeline Commands ---
            RedirectionInfo redir = extractRedirection(parts);
            if (redir.args.length == 0) {
                continue;
            }

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream newOut = null;
            PrintStream newErr = null;

            try {
                if (redir.outputFile != null) {
                    File outFile = new File(redir.outputFile);
                    File parentDir = outFile.getParentFile();
                    if (parentDir != null && !parentDir.exists()) {
                        parentDir.mkdirs();
                    }
                    newOut = new PrintStream(new FileOutputStream(outFile, redir.outputAppend));
                    System.setOut(newOut);
                }

                if (redir.errorFile != null) {
                    File errFile = new File(redir.errorFile);
                    File parentDir = errFile.getParentFile();
                    if (parentDir != null && !parentDir.exists()) {
                        parentDir.mkdirs();
                    }
                    newErr = new PrintStream(new FileOutputStream(errFile, redir.errorAppend));
                    System.setErr(newErr);
                }

                if (tryExecuteBuiltin(redir.args)) {
                    continue;
                }

                String cmd = redir.args[0];
                String pathEnv = System.getenv("PATH");
                String executablePath = null;
                if (pathEnv != null && !pathEnv.isEmpty()) {
                    String[] dirs = pathEnv.split(File.pathSeparator);
                    for (String dir : dirs) {
                        if (dir == null || dir.isEmpty()) continue;
                        File f = new File(dir, cmd);
                        if (f.exists() && f.isFile() && f.canExecute()) {
                            executablePath = f.getAbsolutePath();
                            break;
                        }
                    }
                }

                if (executablePath != null) {
                    try {
                        ProcessBuilder pb = new ProcessBuilder(redir.args);
                        pb.directory(new File(currentDir));

                        if (redir.outputFile != null) {
                            File outFile = new File(redir.outputFile);
                            if (redir.outputAppend) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outFile));
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.to(outFile));
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        }

                        if (redir.errorFile != null) {
                            File errFile = new File(redir.errorFile);
                            if (redir.errorAppend) pb.redirectError(ProcessBuilder.Redirect.appendTo(errFile)); else pb.redirectError(ProcessBuilder.Redirect.to(errFile));
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }

                        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

                        Process p = pb.start();

                        if (redir.background) {
                            int id = getSmallestAvailableJobId();
                            String baseCommand = String.join(" ", redir.args);
                            Job j = new Job(id, p, baseCommand, ++globalSequence);
                            jobs.add(j);
                            long pid = -1;
                            try { pid = p.pid(); } catch (Throwable t) {}
                            System.out.println("[" + id + "] " + pid);
                        } else {
                            p.waitFor();
                        }
                    } catch (Exception e) {
                        System.err.println(cmd + ": error executing program");
                    }
                } else {
                    System.out.println(cmd + ": command not found");
                }

            } finally {
                System.setOut(originalOut);
                System.setErr(originalErr);
                if (newOut != null) newOut.close();
                if (newErr != null) newErr.close();
            }
        }
    }
}