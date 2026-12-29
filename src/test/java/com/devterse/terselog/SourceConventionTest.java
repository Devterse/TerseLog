package com.devterse.terselog;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 바이트코드에 남지 않아 {@link ArchitectureTest}가 볼 수 없는 것(상수만 가져다 쓰는 의존, 메서드 길이, 주석, 반복된 코드, 문구)을 소스에서 검사한다.
 * 기준과 이유는 docs/rules/structure.md "소스 검사". 실패하면 기준을 늘리지 말고 코드를 고친다.
 */
class SourceConventionTest {

    private static final Path MAIN = Path.of("src/main/java");
    private static final int MAX_METHOD_CODE_LINES = 30;
    private static final int MAX_COMMENT_LINES = 15;
    private static final int DUPLICATE_LINES = 6;
    private static final Pattern MEMBER_REFERENCE = Pattern.compile("\\b([A-Z]\\w+)[.#]([a-z]\\w*)\\b(?![./]\\w)");
    /** 다른 클래스를 가리키는 전체 이름(import, import static, 코드 안의 전체 이름). 1: 패키지, 2: 첫 클래스 이름 */
    private static final Pattern API_REFERENCE =
            Pattern.compile(Pattern.quote(ArchitectureTest.API) + "([a-z]+)\\.(?:[a-z]\\w*\\.)*([A-Z]\\w*|\\*)");

    /** 파일 → 줄 */
    private static final Map<Path, List<String>> SOURCES = new HashMap<>();
    /** 클래스의 짧은 이름 → 전체 이름 */
    private static final Map<String, String> CLASSES = new HashMap<>();

    @BeforeAll
    static void readSources() throws IOException {
        for (Path file : files(MAIN, ".java")) {
            SOURCES.put(file, Files.readAllLines(file));
            String name = MAIN.relativize(file).toString().replace(".java", "").replace('/', '.');
            CLASSES.put(name.substring(name.lastIndexOf('.') + 1), name);
        }
        assertThat(SOURCES).as("검사할 소스").hasSizeGreaterThan(100);
    }

    @Test
    @DisplayName("소스의 import와 전체 이름도 계층표 방향으로만 의존한다(상수는 컴파일하면 값만 남아 ArchitectureTest가 못 본다)")
    void sourceReferencesFollowDependencyTable() {
        Path api = MAIN.resolve(ArchitectureTest.API.replace('.', '/'));
        List<String> violations = new ArrayList<>();
        int references = 0;
        for (Map.Entry<Path, List<String>> source : SOURCES.entrySet()) {
            if (!source.getKey().startsWith(api)) {
                continue;
            }
            String from = api.relativize(source.getKey()).getName(0).toString();
            for (String line : source.getValue()) {
                Matcher matcher = API_REFERENCE.matcher(isCode(line) ? line.replace(commentOf(line), "") : "");
                while (matcher.find()) {
                    references++;
                    String to = matcher.group(1);
                    if (!to.equals(from) && !ArchitectureTest.ALLOWED_DEPENDENCIES.getOrDefault(from, Set.of()).contains(to)
                            && !isAcceptedException(source.getKey(), matcher.group(2))) {
                        violations.add(source.getKey().getFileName() + ": " + from + " → " + matcher.group());
                    }
                }
            }
        }
        assertThat(references).as("검사한 참조").isGreaterThan(100);
        assertThat(violations).isEmpty();
    }

    // ArchitectureTest의 ignoreDependency와 같은 인정된 예외(게시판 삭제 전 글 존재 확인)
    private static boolean isAcceptedException(Path from, String to) {
        return from.endsWith("board/service/BoardService.java") && to.equals("PostRepository");
    }

    @Test
    @DisplayName("메서드 본문은 코드 30줄을 넘지 않는다(빈 줄·주석 제외)")
    void methodsAreShort() throws IOException {
        List<String> violations = new ArrayList<>();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, null)) {
            JavacTask task = (JavacTask) compiler.getTask(null, manager, null, List.of("-proc:none"), null,
                    manager.getJavaFileObjectsFromPaths(SOURCES.keySet()));
            SourcePositions positions = Trees.instance(task).getSourcePositions();
            for (CompilationUnitTree unit : task.parse()) {
                List<String> lines = SOURCES.get(MAIN.resolve(MAIN.toAbsolutePath().relativize(Path.of(unit.getSourceFile().toUri()))));
                new TreeScanner<Void, String>() {
                    @Override
                    public Void visitClass(ClassTree node, String owner) {
                        return super.visitClass(node, node.getSimpleName().toString());
                    }

                    @Override
                    public Void visitMethod(MethodTree node, String owner) {
                        if (node.getBody() != null) {
                            int from = (int) unit.getLineMap().getLineNumber(positions.getStartPosition(unit, node.getBody()));
                            int to = (int) unit.getLineMap().getLineNumber(positions.getEndPosition(unit, node.getBody()));
                            long code = to - from < 2 ? 0 : lines.subList(from, to - 1).stream().filter(SourceConventionTest::isCode).count();
                            if (code > MAX_METHOD_CODE_LINES) {
                                violations.add(owner + "." + node.getName() + ": " + code + "줄");
                            }
                        }
                        return super.visitMethod(node, owner);
                    }
                }.scan(unit, null);
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("이어진 주석은 15줄을 넘지 않는다(긴 설명은 docs에 쓰고 가리킨다)")
    void commentsAreShort() {
        List<String> violations = new ArrayList<>();
        SOURCES.forEach((file, lines) -> {
            int length = 0;
            for (int i = 0; i <= lines.size(); i++) {
                if (i < lines.size() && isComment(lines.get(i))) {
                    length++;
                    continue;
                }
                if (length > MAX_COMMENT_LINES) {
                    violations.add(file.getFileName() + ":" + (i - length + 1) + " " + length + "줄");
                }
                length = 0;
            }
        });
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("주석과 문서가 가리키는 우리 클래스의 메서드·필드는 실제로 있다")
    void referencedMembersExist() throws Exception {
        Map<Path, List<String>> targets = new HashMap<>(SOURCES);
        for (Path file : files(Path.of("docs"), ".md")) {
            targets.put(file, Files.readAllLines(file));
        }
        targets.put(Path.of("CLAUDE.md"), Files.readAllLines(Path.of("CLAUDE.md")));

        List<String> violations = new ArrayList<>();
        for (Map.Entry<Path, List<String>> target : targets.entrySet()) {
            boolean java = target.getKey().toString().endsWith(".java");
            for (int i = 0; i < target.getValue().size(); i++) {
                String line = target.getValue().get(i);
                Matcher matcher = MEMBER_REFERENCE.matcher(java ? commentOf(line) : line);
                while (matcher.find()) {
                    String owner = CLASSES.get(matcher.group(1));
                    boolean fileName = matcher.group(2).equals("java");
                    if (owner != null && !fileName && !hasMember(Class.forName(owner, false, getClass().getClassLoader()), matcher.group(2))) {
                        violations.add(target.getKey().getFileName() + ":" + (i + 1) + " " + matcher.group());
                    }
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("같은 코드가 6줄 이상 두 곳에 반복되지 않는다(dto 제외: 필드가 같아도 API마다 따로 바뀐다)")
    void noDuplicatedBlocks() {
        Map<String, String> seen = new HashMap<>();
        List<String> violations = new ArrayList<>();
        SOURCES.forEach((file, lines) -> {
            if (file.toString().contains("/dto/")) {
                return;
            }
            List<Integer> code = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                if (isCode(lines.get(i)) && lines.get(i).strip().length() > 2 && !lines.get(i).startsWith("import ") && !lines.get(i).startsWith("package ")) {
                    code.add(i);
                }
            }
            for (int i = 0; i + DUPLICATE_LINES <= code.size(); i++) {
                String block = String.join("\n", code.subList(i, i + DUPLICATE_LINES).stream().map(n -> lines.get(n).strip()).toList());
                String here = file.getFileName() + ":" + (code.get(i) + 1);
                String before = seen.putIfAbsent(block, here);
                if (before != null) {
                    violations.add(before + " = " + here);
                }
            }
        });
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("사용자에게 보이는 문구는 '패스워드'가 아니라 '비밀번호'로 쓴다")
    void wordingIsConsistent() {
        assertThat(SOURCES.entrySet().stream()
                .filter(source -> source.getValue().stream().anyMatch(line -> line.contains("패스워드")))
                .map(source -> source.getKey().getFileName().toString())).isEmpty();
    }

    private static boolean hasMember(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (Arrays.stream(c.getDeclaredMethods()).map(Method::getName).anyMatch(name::equals)
                    || Arrays.stream(c.getDeclaredFields()).map(Field::getName).anyMatch(name::equals)) {
                return true;
            }
        }
        return Arrays.stream(type.getMethods()).map(Method::getName).anyMatch(name::equals);
    }

    private static boolean isComment(String line) {
        String text = line.strip();
        return text.startsWith("//") || text.startsWith("/*") || text.startsWith("*");
    }

    private static boolean isCode(String line) {
        return !line.isBlank() && !isComment(line);
    }

    // 줄 전체가 주석이면 그 줄, 아니면 줄 끝 주석
    private static String commentOf(String line) {
        if (isComment(line)) {
            return line;
        }
        int start = line.indexOf("// ");
        return start < 0 ? "" : line.substring(start);
    }

    private static List<Path> files(Path root, String extension) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> path.toString().endsWith(extension)).sorted().toList();
        }
    }
}
