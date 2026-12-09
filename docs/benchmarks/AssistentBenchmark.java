import de.dokumentenpilot.app.AssistentErkennung;
import de.dokumentenpilot.app.AssistentSuche;
import kotlin.Pair;
import kotlin.Unit;
import java.util.*;

class AssistentBenchmark {
    public static void main(String[] args) {
        for (String query : List.of("Entgeltnachweis", "Renteninformationen", "Sonderarchiv")) {
            for (int count : new int[]{50, 100, 500, 1000, 5000}) {
                List<Pair<String,String>> docs = new ArrayList<>();
                Map<String,String> text = new HashMap<>();
                docs.add(new Pair<>("a", "Entgeltnachweis Arbeitgeber Alpha.pdf"));
                docs.add(new Pair<>("b", "Entgelt-Nachweis Arbeitgeber Beta 09-2026.pdf"));
                docs.add(new Pair<>("c", "Entgeltnachweis Korrektur Arbeitgeber Beta 09-2026.pdf"));
                docs.add(new Pair<>("d", "Renteninformation Testperson Alpha.pdf"));
                docs.add(new Pair<>("e", "Renteninformation Testperson Beta.pdf"));
                docs.add(new Pair<>("f", "Sonderarchiv.pdf"));
                for (int i = 6; i < count; ++i) {
                    var id = "synthetic-" + i;
                    docs.add(new Pair<>(id, "Synthetische Ablage " + i + ".pdf"));
                    text.put(id, "Synthetischer Archivtext ohne Fachbezug. ".repeat(5));
                }
                var anfrage = Objects.requireNonNull(AssistentErkennung.INSTANCE.erkennen(query));
                List<Pair<String,String>> result = List.of();
                long[] timings = new long[9];
                for (int i = -3; i < timings.length; i++) {
                    long start = System.nanoTime();
                    result = AssistentSuche.INSTANCE.assistentTreffer(docs, text, anfrage, ignored -> Unit.INSTANCE,
                        ignored -> Unit.INSTANCE, null);
                    if (i >= 0) timings[i] = System.nanoTime() - start;
                }
                Arrays.sort(timings);
                System.out.printf(Locale.ROOT, "%s %d %d %.3f%n", query, count, result.size(), timings[timings.length/2]/1e6);
            }
        }
    }
}
