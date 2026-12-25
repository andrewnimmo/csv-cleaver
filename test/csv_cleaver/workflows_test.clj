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
   tag cannot come back unnoticed in a new workflow, a new step or a hand edit."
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
