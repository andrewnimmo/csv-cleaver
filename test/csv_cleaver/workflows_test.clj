(ns csv-cleaver.workflows-test
  "The GitHub workflows, checked as source.

   A workflow names the actions it runs. A name such as `actions/checkout@v7`
   is a tag, and whoever controls that repository can move a tag to different
   code; the next run then executes it with this repository's token — in the
   release workflow, with permission to publish. A commit SHA cannot be moved.
   So every action is named by its full commit SHA, and the release that commit
   belongs to sits in a comment on the same line, because forty hex digits tell
   a reader nothing.

   This does not ask GitHub whether a SHA really is the release its comment
   names: that needs the network, and is checked when a pin is written. What is
   checked here is the form, on every `uses:` line of every workflow, so that a
   tag cannot come back unnoticed in a new workflow, a new step or a hand edit.

   The dependency caches are checked the same way: every job that caches saves
   under a key of its own."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]))

(defn- workflow-files
  "Every workflow in this checkout. The folder is found from this file's own
   place on the classpath, not from wherever the JVM happened to be started."
  []
  (let [^java.io.File here (io/file (io/resource "csv_cleaver/workflows_test.clj"))
        root (-> here .getParentFile .getParentFile .getParentFile)]
    (->> (.listFiles (io/file root ".github" "workflows"))
         (filter (fn [^java.io.File f] (re-find #"\.ya?ml$" (.getName f))))
         (sort-by (fn [^java.io.File f] (.getName f))))))

(defn- uses-lines
  "Every line of a workflow that sets `uses`, with where it is. Anything after
   a `#` is a comment and is not searched, so prose about what a step uses does
   not count; a `uses` written in any other YAML form still does, and then fails
   the check below for not being the one form this project writes."
  [^java.io.File file]
  (keep-indexed (fn [i line]
                  (when (re-find #"\buses\b[\"']?\s*:" (first (str/split line #"#" 2)))
                    {:where (str (.getName file) ":" (inc i)) :line line}))
                (str/split-lines (slurp file))))

(def ^:private pinned-uses
  "`uses: owner/repo@<full commit SHA> # v1.2.3`, with an optional path inside
   the repository and an optional leading dash."
  #"\s*(?:-\s+)?uses:\s+[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_./-]+)?@[0-9a-f]{40}\s+#\s*v?\d+\.\d+\.\d+\s*")

(deftest every-action-is-pinned-by-commit-sha
  (testing "a tag or a branch after the @ is a name someone else can repoint;
            only a full commit SHA says which code runs. Read from the folder,
            not from a list of files, so a workflow added later is covered
            without anyone remembering to add it here."
    (let [files (workflow-files)
          uses  (mapcat uses-lines files)]
      (is (seq files)
          "there are workflows to read — an empty folder would pass everything below")
      (is (seq uses)
          "and they use actions — finding none means the search is broken, not that all is well")
      (doseq [{:keys [where line]} uses]
        (is (re-matches pinned-uses line)
            (str where " must read `uses: owner/repo@<40-digit commit SHA> # v1.2.3`,"
                 " not a tag or a branch: " (str/trim line)))))))

;; ── Dependency caches ───────────────────────────────────────────────────────
;;
;; Read line by line, as the pins are: a job is a name indented by two spaces
;; under `jobs:`, a step begins at a dash, and a cache step is one that uses
;; the cache action. A key or a prefix written in a form this does not read
;; fails the check below instead of passing it unseen.

(defn- code
  "A line without its comment."
  [line]
  (first (str/split line #"#" 2)))

(defn- indent
  [line]
  (count (re-find #"^\s*" line)))

(defn- spaceless
  "Text with its spaces taken out, so that `${{ runner.os }}` and
   `${{runner.os}}` are the same expression."
  [text]
  (str/replace text #"\s+" ""))

(defn- jobs-of
  "The jobs of a workflow, in order, each with its lines."
  [^java.io.File file]
  (:jobs
   (reduce (fn [{:keys [inside? jobs] :as acc} line]
             (let [job (second (re-matches #"  ([A-Za-z0-9_-]+):\s*" line))]
               (cond
                 (re-matches #"jobs:\s*" line)   (assoc acc :inside? true)
                 (re-matches #"[A-Za-z].*" line) (assoc acc :inside? false)
                 (not inside?)                   acc
                 job                             (update acc :jobs conj {:job job :lines []})
                 (seq jobs)                      (update-in acc [:jobs (dec (count jobs)) :lines] conj line)
                 :else                           acc)))
           {:inside? false :jobs []}
           (str/split-lines (slurp file)))))

(defn- steps-of
  "A job's steps, each with its lines."
  [lines]
  (reduce (fn [steps line]
            (cond
              (re-matches #"\s+- .*" line) (conj steps [line])
              (seq steps)                  (update steps (dec (count steps)) conj line)
              :else                        steps))
          []
          lines))

(defn- restore-prefixes
  "What a cache step lists under `restore-keys`, one prefix per entry: on the
   same line, or on the more deeply indented lines that follow a block mark."
  [step]
  (let [step (mapv code step)]
    (vec
     (mapcat (fn [i]
               (let [line  (step i)
                     value (some-> (re-matches #"\s+restore-keys:\s*(.*)" line) second str/trim)]
                 (cond
                   (nil? value)
                   nil

                   (or (str/blank? value) (re-matches #"[|>][+-]?" value))
                   (->> (subvec step (inc i))
                        (take-while #(or (str/blank? %) (> (indent %) (indent line))))
                        (map str/trim)
                        (remove str/blank?))

                   :else
                   [value])))
             (range (count step))))))

(defn- cache-steps
  "Every step of a workflow that runs the cache action: the job it belongs to,
   its key and its restore prefixes, all as written."
  [^java.io.File file]
  (for [{:keys [job lines]} (jobs-of file)
        step                (steps-of lines)
        :when               (some #(re-find #"\buses:\s+actions/cache[@/]" (code %)) step)]
    {:where     (str (.getName file) ", job " job)
     :cache-key (some #(second (re-matches #"\s+key:\s*(\S.*?)\s*" (code %))) step)
     :prefixes  (restore-prefixes step)}))

(deftest every-job-keeps-a-dependency-cache-of-its-own
  (testing "a cache is written once, by the first job to finish, and is never
            added to. Jobs that share a key therefore share that one job's
            downloads: every other job fetches its own tooling again on each
            run, and fails when a registry refuses it. So each job saves under
            a key no other job uses, in any workflow, and looks for an earlier
            cache only under the start of its own key."
    (let [found  (mapcat cache-steps (workflow-files))
          caches (filter :cache-key found)]
      (is (seq found)
          "there are cache steps to read — finding none means the search is broken, not that all is well")
      (doseq [{:keys [where cache-key]} found]
        (is (some? cache-key)
            (str where ": the cache step's key must be on one line, as `key: …`")))
      (doseq [[written sharers] (group-by (comp spaceless :cache-key) caches)
              :let [jobs (distinct (map :where sharers))]]
        (is (= 1 (count jobs))
            (str "the key " written " is shared by " (str/join " and by " jobs))))
      (doseq [{:keys [where cache-key prefixes]} caches
              prefix prefixes]
        (is (str/starts-with? (spaceless cache-key) (spaceless prefix))
            (str where ": the restore prefix " prefix " is not the start of its own key " cache-key))
        (doseq [other caches
                :when (not= where (:where other))]
          (is (not (str/starts-with? (spaceless (:cache-key other)) (spaceless prefix)))
              (str where ": the restore prefix " prefix
                   " would also find the cache of " (:where other))))))))
