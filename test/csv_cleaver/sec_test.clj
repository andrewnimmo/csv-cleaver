(ns csv-cleaver.sec-test
  "The advisory scan's wiring (dev/sec.clj, `bb sec`, the CI step).

   What the scanner finds is GitHub's to say, and is seen by running it. What
   is held here is everything around it that could quietly stop it from
   meaning anything: a scan that no longer fails on a finding, that looks at
   fewer dependencies, that runs with no token and reports nothing, whose
   exit status is dropped, or that has fallen out of the gate or out of CI.

   The expectations come from clj-watson's documented options and from the
   project's rule for the scan — GitHub's advisories, every alias, a finding
   fails the build — not from the task's own output. Nothing here uses the
   network or a real token: the process is a stand-in."
  (:require
   [clojure.edn :as edn]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [sec]))

(def ^:private root
  "This checkout, found from this file's own place on the classpath, not from
   wherever the JVM happened to be started."
  (let [^java.io.File here (io/file (io/resource "csv_cleaver/sec_test.clj"))]
    (-> here .getParentFile .getParentFile .getParentFile)))

(defn- project-file [& parts]
  (slurp (apply io/file root parts)))

(defn- recording-runner
  "A stand-in for the process: remembers what it was asked to run and
   answers with `exit`."
  [calls exit]
  (fn [dir extra-env command]
    (swap! calls conj {:dir dir :env extra-env :command command})
    exit))

(deftest the-scan-covers-every-alias-and-fails-on-a-finding
  (testing "clj-watson's options: -p the deps.edn, -a * for every alias,
            -t github-advisory for GitHub's database, -f to exit non-zero on
            any finding; through the alias deps.edn defines"
    (is (= ["clojure" "-M:clj-watson" "scan"
            "-p" "deps.edn" "-a" "*" "-t" "github-advisory" "-f"]
           (sec/scan-command "deps.edn")))))

(deftest the-token-comes-from-the-environment-first
  (testing "CI passes the job's own token in the environment; a developer's
            machine has the GitHub CLI's login. Blank is the same as absent."
    (is (= ["from-env" "GITHUB_TOKEN in the environment"]
           (sec/token {"GITHUB_TOKEN" "from-env"} (fn [] "from-cli"))))
    (is (= ["from-cli" "the GitHub CLI's login"]
           (sec/token {} (fn [] " from-cli\n")))
        "the CLI prints a line ending")
    (is (= ["from-cli" "the GitHub CLI's login"]
           (sec/token {"GITHUB_TOKEN" "  "} (fn [] "from-cli"))))
    (is (nil? (sec/token {} (fn [] nil))))
    (is (nil? (sec/token {"GITHUB_TOKEN" ""} (fn [] "  \n"))))))

(deftest without-a-token-nothing-runs-and-the-task-fails
  (testing "a scan that asked GitHub nothing must not look like a clean one"
    (let [calls (atom [])
          code  (atom nil)
          out   (with-out-str
                  (reset! code (sec/run "/a/root" {} (fn [] nil) (recording-runner calls 0))))]
      (is (= 1 @code))
      (is (= [] @calls) "no process was started")
      (is (str/includes? out "NOT RUN")))))

(deftest the-scan-runs-in-the-root-and-its-exit-status-is-the-tasks
  (testing "the command runs in the root it was given, with the token in its
            environment and nowhere else; whatever the scan exits with, the
            task exits with"
    (doseq [exit [0 1 7]]
      (let [calls (atom [])
            code  (atom nil)]
        (with-out-str
          (reset! code (sec/run "/a/root" {"GITHUB_TOKEN" "t0ken"} (fn [] nil)
                                (recording-runner calls exit))))
        (is (= exit @code))
        (is (= [{:dir     "/a/root"
                 :env     {"GITHUB_TOKEN" "t0ken"}
                 :command (sec/scan-command "deps.edn")}]
               @calls))))))

(deftest the-token-is-never-printed
  (testing "the task's own lines go to the CI log; the token must not"
    (let [out (with-out-str
                (sec/run "/a/root" {"GITHUB_TOKEN" "s3cret-t0ken"} (fn [] nil)
                         (recording-runner (atom []) 0)))]
      (is (not (str/includes? out "s3cret-t0ken")))
      (is (str/includes? out "GITHUB_TOKEN in the environment")
          "it says where the token came from, not what it is"))))

(deftest the-scanner-is-pinned-by-tag-and-full-commit
  (testing "the alias the command names exists, keeps the scanner off the
            application's classpath, and names it by a release tag and the
            full commit SHA — a short SHA or a tag alone can be repointed or
            collide"
    (let [deps      (edn/read-string (project-file "deps.edn"))
          alias-key (keyword (subs (second (sec/scan-command "deps.edn")) (count "-M:")))
          scanner   (get-in deps [:aliases alias-key])
          coord     (get-in scanner [:replace-deps 'io.github.clj-holmes/clj-watson])]
      (is (= :clj-watson alias-key))
      (is (some? scanner) "deps.edn defines the alias")
      (is (re-matches #"v\d+\.\d+\.\d+" (str (:git/tag coord))))
      (is (re-matches #"[0-9a-f]{40}" (str (:git/sha coord))))
      (is (= ["-m" "clj-watson.cli"] (:main-opts scanner))))))

(deftest the-gate-runs-the-scan
  (testing "`bb check` is documented as everything CI runs, so it depends on
            `sec`, and the `sec` task is the one that calls this namespace"
    (let [bb      (project-file "bb.edn")
          depends (second (re-find #"(?s)\n  check\s*\{.*?:depends\s+\[([^\]]*)\]" bb))]
      (is (some? depends) "the check task and its :depends were found")
      (is (contains? (set (str/split (str/trim (str depends)) #"\s+")) "sec"))
      (is (re-find #"code \(sec/run root\)\]\s+\(when-not \(zero\? code\) \(System/exit code\)\)" bb)
          "the task exits with the scan's own status when it is not zero"))))

(defn- jobs
  "Job name → that job's text, from a workflow's `jobs:` section."
  [workflow]
  (let [section (second (str/split workflow #"(?m)^jobs:\s*$" 2))]
    (into {}
          (for [part (str/split (str section) #"(?m)^  (?=[A-Za-z_-]+:\s*$)")
                :let [[_ job-name] (re-find #"^([A-Za-z_-]+):\s*\n" part)]
                :when job-name]
            [job-name part]))))

(defn- step
  "The lines of the step with this name in a job's text, comments left out;
   nil when the job has no such step."
  [job step-name]
  (some (fn [part]
          (let [lines (->> (str/split-lines part)
                           (map str/trim)
                           (remove #(str/starts-with? % "#")))]
            (when (= (str "name: " step-name) (first lines))
              (set lines))))
        (str/split (str job) #"(?m)^      - ")))

(deftest ci-runs-the-scan-on-every-pull-request-and-push
  (testing "the step sits in the test job of ci.yml — the workflow that runs
            on pull requests — on its Linux leg, with the job's own token in
            the variable clj-watson reads"
    (let [ci   (project-file ".github" "workflows" "ci.yml")
          scan (step (get (jobs ci) "test") "Advisory scan")]
      (is (re-find #"(?m)^  pull_request:" ci) "ci.yml runs on pull requests")
      (is (some? scan) "the test job has a step named Advisory scan")
      (is (contains? scan "if: runner.os == 'Linux'"))
      (is (contains? scan "GITHUB_TOKEN: ${{ github.token }}"))
      (is (contains? scan "run: bb sec")))))
