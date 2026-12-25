(ns csv-cleaver.docs-check-test
  "The documentation lint's rules (dev/docs_check.clj, `bb docs-check`).

   The expectations come from the documentation rule and from GFM's table
   syntax, never from the tool's own output. The lint and most of these
   tests were ported from a sibling project; the escaped-pipe cases and the
   command's exit code are this repository's own.

   Nothing here asks GitHub anything: the render check is given a stand-in
   renderer. The real renderer is exercised by `bb docs-check` itself, in
   `bb check` and in CI."
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [csv-cleaver.test-util :as tu]
   [docs-check :as dc]))

(defn- with-good-file
  "A folder holding GOOD.md, the one link target the snippets rely on."
  [f]
  (tu/with-temp-dir [dir]
    (tu/write-file dir "GOOD.md" "# good\n")
    (f (str dir))))

(deftest cells-are-counted-by-unescaped-pipes
  (testing "cells split on unescaped pipes; pipes inside code spans are
            counted separately, because GFM splits on those too"
    (is (= [2 0] (dc/cell-count "| a | b |")))
    (is (= [2 0] (dc/cell-count "a | b")))
    (is (= [2 0] (dc/cell-count "| a \\| b | c |")) "an escaped pipe is text")
    (is (= [3 1] (dc/cell-count "| `x|y` | 2 |"))
        "GFM splits on the pipe inside the code span too")))

(deftest an-escaped-pipe-inside-a-code-span-is-a-literal-pipe
  (testing "GFM specification, example 200: the row | b `\\|` az | is one
            cell holding <code>|</code>. This is where the lint differs from
            the file it was ported from, which counted the escaped pipe."
    (is (= [1 0] (dc/cell-count "| b `\\|` az |")))
    (is (= [1 0] (dc/cell-count "| b **\\|** im |")))
    (with-good-file
      (fn [dir]
        (is (= [] (dc/check-text "# T\n\n| f\\|oo |\n| ------ |\n| b `\\|` az |\n" dir false))
            "the specification's own example passes")
        (is (= ["line 5: unescaped | inside a code span in a table row"
                "line 5: 2 cells, header has 1"]
               (dc/check-text "# T\n\n| foo |\n| ------ |\n| b `|` az |\n" dir false))
            "the same row without the escape is still caught")))))

(deftest fenced-blocks-are-invisible-and-must-balance
  (testing "fenced blocks are invisible to the structural checks"
    (let [{:keys [visible balanced?]}
          (dc/strip-fenced ["# T" "```" "| not a table |" "```" "text"])]
      (is (true? balanced?))
      (is (= [[0 "# T"] [4 "text"]] visible))))
  (testing "a fence that is opened and never closed does not balance"
    (is (false? (:balanced? (dc/strip-fenced ["```" "x"]))))))

(deftest a-separator-row-is-recognised
  (testing "three or more dashes per cell, optional alignment colons,
            optional outer pipes"
    (is (re-find dc/separator "|---|:---:|---:|"))
    (is (re-find dc/separator "--- | ---"))
    (is (nil? (re-find dc/separator "| 1 | 2 |")))))

(deftest each-known-bad-snippet-is-caught-with-the-rules-message
  (with-good-file
    (fn [dir]
      (let [problems (fn [name] (dc/check-text (get dc/bad-snippets name) dir false))]
        (is (= ["unbalanced code fences"] (problems "unbalanced fence")))
        (is (= ["line 5: 3 cells, header has 2"] (problems "cell count")))
        (is (some #(str/includes? % "unescaped | inside a code span")
                  (problems "pipe in code span")))
        (is (= ["line 4: table row(s) without a separator row (orphan)"]
               (problems "orphan row")))
        (is (= ["line 3: heading level jumps from h1 to h3"] (problems "heading jump")))
        (is (= ["link target missing: no-such-file.md"] (problems "missing link")))))))

(deftest a-table-broken-by-a-blank-line-is-caught
  (testing "the defect this repository's ledger once had: a blank line ends a
            table, and the rows after it render as plain text"
    (with-good-file
      (fn [dir]
        (is (= ["line 7: table row(s) without a separator row (orphan)"]
               (dc/check-text "# T\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n| 3 | 4 |\n" dir false)))))))

(deftest a-good-document-passes
  (testing "links with http, mailto or an anchor, :line suffixes, and pipes
            in fences or in code spans outside tables"
    (with-good-file
      (fn [dir]
        (is (= [] (dc/check-text dc/good-snippet dir false)))
        (is (= [] (dc/check-text
                   "See [a](https://x.y), [b](mailto:a@b), [c](#top), [d](GOOD.md:12), [e](GOOD.md#sec).\n"
                   dir false)))))))

(deftest the-render-check-reads-githubs-answer
  (testing "a paragraph starting with a pipe, or a table count that differs
            from the source's, fails; a matching render passes; a renderer
            that refuses is a failure, never a pass"
    (let [ok     (fn [_] {:exit 0 :out "<h1>T</h1><table></table>" :err ""})
          orphan (fn [_] {:exit 0 :out "<p>| a |</p>" :err ""})
          broken (fn [_] {:exit 1 :out "" :err "HTTP 401"})]
      (is (= [] (dc/render-problems "x" 1 ok)))
      (is (= ["a rendered paragraph starts with | (a table did not render)"
              "rendered 0 table(s), source has 1"]
             (dc/render-problems "x" 1 orphan)))
      (is (= ["GitHub render failed: HTTP 401"] (dc/render-problems "x" 0 broken))))))

(deftest the-request-body-is-a-json-string
  (is (= "\"a\\\"b\\\\c\\nd\"" (dc/json-string "a\"b\\c\nd")))
  (is (= "\"\\u0001\"" (dc/json-string "\u0001"))))

(deftest the-lints-own-self-test-passes
  (testing "its printed lines are not this test's concern"
    (is (true? (let [r (atom nil)]
                 (with-out-str (reset! r (dc/self-test)))
                 @r)))))

(deftest the-command-fails-when-a-document-does
  (testing "exit 0 when README.md and every docs/*.md pass, 1 when one does
            not; the documents are found under the root it is given"
    (tu/with-temp-dir [root]
      (tu/write-file root "README.md" "# Read me\n\nSee [the guide](docs/GUIDE.md).\n")
      (tu/write-file root "docs/GUIDE.md" "# Guide\n\n| a | b |\n|---|---|\n| 1 | 2 |\n")
      (let [run (fn [] (let [code (atom nil)
                             out  (with-out-str
                                    (reset! code (dc/run (str root) ["--no-render"])))]
                         [@code out]))
            [code out] (run)]
        (is (= 0 code))
        (is (str/includes? out "docs-check: 2/2 files pass"))
        (tu/write-file root "docs/BROKEN.md" "# Broken\n\n| a | b |\n|---|---|\n| 1 | 2 | 3 |\n")
        (let [[code out] (run)]
          (is (= 1 code))
          (is (str/includes? out "BROKEN.md: FAIL"))
          (is (str/includes? out "docs-check: 2/3 files pass")))))))
