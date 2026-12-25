(ns docs-check
  "bb docs-check — documentation is verified like code. Structural markdown
   lint plus GitHub's own renderer over README.md and docs/*.md:

     1. code fences are balanced;
     2. every table row has the header's cell count, counting unescaped
        pipes, and no unescaped pipe hides inside a code span (GFM splits
        on it);
     3. a line starting with | is part of a table with a separator row (no
        orphan rows);
     4. heading levels never jump by more than one;
     5. relative link targets exist (a :line suffix or #anchor is allowed);
     6. through GitHub's renderer (POST /markdown, gfm): no rendered
        paragraph starts with |, and the rendered table count equals the
        source's.

   Usage: bb docs-check [--no-render] [--self-test] [files…]
   Exit 0 = every file passes; 1 = problems (listed).
   --no-render skips check 6 (offline use — say so in the ledger).
   --self-test feeds known-bad snippets through checks 1–5 and expects each
   to fail, and a known-good snippet to pass.

   Ported 2026-12-25 from a sibling project's dev/docs_check.clj. The checks, the
   messages and the exit codes are that file's, with one difference: there
   a pipe inside a code span counts against a table row even when it is
   escaped; here only an unescaped one does. GFM reads an escaped pipe
   inside a code span in a table cell as a literal pipe (specification,
   example 200), GitHub's renderer does the same, and docs/SECURITY.md
   lists the characters an output name may not hold that way.

   The root is an argument — bb.edn passes the folder it lives in — never
   the working directory. Plain Clojure: loadable by bb (the task) and by
   the JVM (the test suite, which pins these functions)."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as sh]
            [clojure.string :as str]))

(def code-span #"`[^`\n]*`")
(def fence #"^(```|~~~)")
(def separator #"^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*$")

(defn strip-fenced
  "The lines outside fenced blocks as [index line] pairs, and whether the
   fences balance."
  [lines]
  (loop [[l & more :as ls] lines i 0 in-fence? false fences 0 out []]
    (if (empty? ls)
      {:visible out :balanced? (even? fences)}
      (if (re-find fence l)
        (recur more (inc i) (not in-fence?) (inc fences) out)
        (recur more (inc i) in-fence? fences (if in-fence? out (conj out [i l])))))))

(defn cell-count
  "[cells code-pipes]: the cells of a table row by unescaped pipes, and how
   many unescaped pipes hide inside code spans (GFM splits on those too; an
   escaped one is a literal pipe wherever it sits)."
  [row]
  (let [s (str/trim row)
        s (if (str/starts-with? s "|") (subs s 1) s)
        s (if (and (str/ends-with? s "|") (not (str/ends-with? s "\\|"))) (subs s 0 (dec (count s))) s)
        code-pipes (reduce + 0 (map #(count (re-seq #"(?<!\\)\|" %)) (re-seq code-span s)))
        unescaped (count (re-seq #"(?<!\\)\|" s))]
    [(inc unescaped) code-pipes]))

(defn table-blocks
  "Runs of consecutive visible lines that start with |, as [start-index rows]."
  [visible]
  (->> visible
       (partition-by (fn [[_ l]] (str/starts-with? (str/triml l) "|")))
       (filter (fn [run] (str/starts-with? (str/triml (second (first run))) "|")))
       (map (fn [run] [(first (first run)) (mapv second run)]))))

(defn- hex-escape
  "\\u00XX for a control character."
  [c]
  (let [h (Long/toHexString (int (first c)))]
    (str "\\u" (apply str (repeat (- 4 (count h)) "0")) h)))

(defn json-string
  "A JSON string literal for the renderer's request body (no JSON library on
   the JVM test classpath, and two fields do not need one)."
  [s]
  (str "\""
       (str/replace s #"[\"\\\u0000-\u001f]"
                    (fn [c] (case c
                              "\"" "\\\"" "\\" "\\\\" "\n" "\\n" "\r" "\\r" "\t" "\\t"
                              (hex-escape c))))
       "\""))

(defn render-problems
  "Check 6: the text through GitHub's renderer; ntables is the source's
   table count. `renderer` is a function of the request body returning
   {:exit :out :err} (gh api by default; injected by the tests)."
  ([text ntables] (render-problems text ntables
                                   (fn [body] (sh/sh "gh" "api" "-X" "POST" "/markdown" "--input" "-" :in body))))
  ([text ntables renderer]
   (try
     (let [{:keys [exit out err]} (renderer (str "{\"text\":" (json-string text) ",\"mode\":\"gfm\"}"))]
       (if-not (zero? exit)
         [(str "GitHub render failed: " (str/trim (subs (str err) 0 (min 200 (count (str err))))))]
         (let [html (str out)
               nt (count (re-seq #"<table" html))]
           (cond-> []
             (re-find #"<p>\s*\|" html) (conj "a rendered paragraph starts with | (a table did not render)")
             (not= nt ntables) (conj (str "rendered " nt " table(s), source has " ntables))))))
     (catch Exception e [(str "GitHub render error: " (.getMessage e))]))))

(defn check-text
  "Every problem in one markdown text; base-dir resolves relative links.
   render? runs check 6 through `renderer` (nil = gh api)."
  ([text base-dir render?] (check-text text base-dir render? nil))
  ([text base-dir render? renderer]
   (let [lines (str/split-lines text)
         {:keys [visible balanced?]} (strip-fenced lines)
         problems (atom (if balanced? [] ["unbalanced code fences"]))
         ntables (atom 0)]
     (doseq [[start rows] (table-blocks visible)]
       (if (or (< (count rows) 2) (not (re-find separator (second rows))))
         (swap! problems conj (str "line " (inc start) ": table row(s) without a separator row (orphan)"))
         (let [[n cp] (cell-count (first rows))]
           (swap! ntables inc)
           (when (pos? cp)
             (swap! problems conj (str "line " (inc start) ": unescaped | inside a code span in a table row")))
           (doseq [[j r] (map-indexed vector (rest rows))]
             (let [[m cpj] (cell-count r)
                   line (+ start 2 j)]
               (when (pos? cpj)
                 (swap! problems conj (str "line " line ": unescaped | inside a code span in a table row")))
               (when (not= m n)
                 (swap! problems conj (str "line " line ": " m " cells, header has " n))))))))
     (loop [[[i l] & more :as vs] visible prev nil]
       (when (seq vs)
         (if-let [[_ hashes] (re-find #"^(#{1,6})\s" l)]
           (let [lvl (count hashes)]
             (when (and prev (> lvl (inc prev)))
               (swap! problems conj (str "line " (inc i) ": heading level jumps from h" prev " to h" lvl)))
             (recur more lvl))
           (recur more prev))))
     (let [visible-text (str/join "\n" (map second visible))]
       (doseq [[_ target] (re-seq #"\[[^\]]*\]\(([^)\s]+)\)" visible-text)]
         (when-not (re-find #"^(https?:|mailto:|#)" target)
           (let [t (-> target (str/split #"#" 2) first (str/replace #":\d+$" ""))]
             (when (and (seq t) (not (.exists (io/file base-dir t))))
               (swap! problems conj (str "link target missing: " target)))))))
     (when render?
       (swap! problems into (if renderer
                              (render-problems text @ntables renderer)
                              (render-problems text @ntables))))
     @problems)))

(defn check-file [path render?]
  (let [f (io/file path)]
    (check-text (slurp f) (.getParent (.getAbsoluteFile f)) render?)))

(def bad-snippets
  {"unbalanced fence" "# T\n\n```clojure\n(+ 1 2)\n"
   "cell count" "# T\n\n| a | b |\n|---|---|\n| 1 | 2 | 3 |\n"
   "pipe in code span" "# T\n\n| a | b |\n|---|---|\n| `x|y` | 2 |\n"
   "orphan row" "# T\n\nText.\n| a | b |\nMore text.\n"
   "heading jump" "# T\n\n### Deep\n"
   "missing link" "# T\n\nSee [x](no-such-file.md).\n"})

(def good-snippet
  (str "# Title\n\nSome text with a [link](GOOD.md) and `code|with|pipes` outside tables.\n\n"
       "## Section\n\n| a | b |\n|---|---|\n| 1 | `two` |\n| 3 | 4 |\n\n```bash\necho '| not a table |'\n```\n"))

(defn self-test
  "Checks 1–5 over the known-bad snippets (each must be caught) and the good
   one (must pass); true when the lint behaves."
  []
  (let [dir (.toFile (java.nio.file.Files/createTempDirectory "docs-check" (make-array java.nio.file.attribute.FileAttribute 0)))]
    (spit (io/file dir "GOOD.md") "# good\n")
    (let [bad-ok (reduce (fn [ok [name snippet]]
                           (let [probs (check-text snippet (str dir) false)]
                             (println (str "self-test " name ": " (if (seq probs) "caught" "MISSED")
                                           (when (seq probs) (str " — " (first probs)))))
                             (and ok (boolean (seq probs)))))
                         true (sort-by key bad-snippets))
          probs (check-text good-snippet (str dir) false)]
      (println (str "self-test good snippet: " (if (empty? probs) "passes" (str "FALSE ALARM — " (str/join "; " probs)))))
      (and bad-ok (empty? probs)))))

(defn default-files
  "README.md and docs/*.md under the project root, docs sorted."
  [root]
  (cons (str (io/file root "README.md"))
        (->> (.listFiles (io/file root "docs"))
             (filter #(and (.isFile %) (str/ends-with? (.getName %) ".md")))
             (map str)
             sort)))

(defn relative [root path]
  (let [r (.toAbsolutePath (.toPath (io/file root)))
        p (.toAbsolutePath (.toPath (io/file path)))]
    (if (.startsWith p r) (str (.relativize r p)) (str path))))

(defn run
  "The command: prints per-file verdicts and the summary; returns the exit
   code (0 all pass, 1 problems)."
  [root args]
  (let [render? (not (some #{"--no-render"} args))
        files (remove #(str/starts-with? % "--") args)]
    (if (some #{"--self-test"} args)
      (if (self-test) 0 1)
      (let [files (if (seq files) files (default-files root))]
        (when-not render? (println "docs-check: GitHub render check SKIPPED (--no-render)"))
        (let [failed (reduce (fn [failed f]
                               (let [probs (check-file f render?)
                                     rel (relative root f)]
                                 (if (seq probs)
                                   (do (println (str "docs-check " rel ": FAIL"))
                                       (doseq [p probs] (println (str "  - " p)))
                                       (inc failed))
                                   (do (println (str "docs-check " rel ": OK")) failed))))
                             0 files)]
          (println (str "docs-check: " (- (count files) failed) "/" (count files) " files pass"
                        (when-not render? " (structural checks only)")))
          (if (pos? failed) 1 0))))))
