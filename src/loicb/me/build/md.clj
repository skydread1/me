(ns loicb.me.build.md
  "Markdown loader for the site content in content/: blog posts, projects
   and pages.

   Parses YAML frontmatter via clj-yaml, extracts TLDR sections, and derives
   slug and title from filename. A project file's slug is its project tag.

   Raw markdown is stored (not HTML). The browser renders it at runtime
   via marked + highlight.js. md->html renders it at build time, for the
   RSS feeds and the static pages.

   Provides the macro `content-data` for embedding content in CLJS at compile time."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clj-yaml.core :as yaml]
            [malli.core :as m]
            [malli.error :as me]
            [loicb.me.util :as util])
  (:import [org.commonmark.parser Parser]
           [org.commonmark.renderer.html HtmlRenderer]
           [org.commonmark.ext.gfm.tables TablesExtension]))

(def blog-dir "./content/blog/")

(def projects-dir "./content/projects/")

(def pages-dir "./content/pages/")

(def words-per-minute 200)

(def repos-schema
  [:vector [:vector :string]])

(def post-schema
  [:map
   [:slug :string]
   [:title :string]
   [:date :string]
   [:md-content :string]
   [:md-content-short :string]
   [:reading-minutes :int]
   [:tags {:optional true} [:vector :string]]
   [:rss-feeds {:optional true} [:vector :string]]
   [:aliases {:optional true} [:vector :string]]
   [:unlisted {:optional true} :boolean]
   [:repos {:optional true} repos-schema]])

(def project-schema
  [:map
   [:tag :string]
   [:name :string]
   [:md-content :string]
   [:repos {:optional true} repos-schema]])

(def page-schema
  [:and
   [:map
    [:slug :string]
    [:title :string]
    [:md-content :string]
    [:description {:optional true} :string]
    [:nav {:optional true} :string]
    [:layout {:optional true} [:enum "cards"]]
    [:generated-by {:optional true} :string]
    [:generated-from {:optional true} :string]
    [:date {:optional true} :string]]
   [:fn {:error/message "a page with generated-by needs a date"}
    (fn [{:keys [generated-by date]}] (or (nil? generated-by) (some? date)))]])

(def ^:private extensions [(TablesExtension/create)])
(def ^:private md-parser (-> (Parser/builder) (.extensions extensions) .build))
(def ^:private html-renderer (-> (HtmlRenderer/builder) (.extensions extensions) .build))

(defn md->html
  "Convert markdown string to HTML via commonmark-java."
  [markdown-str]
  (.render html-renderer (.parse md-parser markdown-str)))

(defn filepath->slug
  "Derive URL slug from filepath.
   `Getting Started with Replicant.md` -> `getting-started-with-replicant`"
  [filepath]
  (-> (io/file filepath)
      .getName
      (str/replace #"\.md$" "")
      util/slugify))

^:rct/test
(comment
  (filepath->slug "content/blog/Getting Started with Replicant.md")
  ;=> "getting-started-with-replicant"

  (filepath->slug "The Dispatch-of Pattern.md")
  ;=> "the-dispatch-of-pattern"
  )

(defn filepath->title
  "Derive post title from filepath (filename without .md extension)."
  [filepath]
  (-> (io/file filepath)
      .getName
      (str/replace #"\.md$" "")))

^:rct/test
(comment
  (filepath->title "content/blog/Getting Started with Replicant.md")
  ;=> "Getting Started with Replicant"
  )

(defn extract-tldr
  "Extract TLDR section from markdown content.
   Returns {:tldr \"...\" :full-content \"...\"}."
  [markdown-content]
  (let [pattern #"(?i)##\s+(TLDR|Summary)\s*\n([\s\S]*?)(?=\n##|\z)"]
    (if-let [matches (re-find pattern markdown-content)]
      {:tldr         (str/trim (nth matches 2))
       :full-content (str/trim (str/replace markdown-content pattern ""))}
      {:tldr         ""
       :full-content (str/trim markdown-content)})))

^:rct/test
(comment
  (extract-tldr "## TLDR\n\nShort summary.\n\n## Intro\n\nFull content here.")
  ;=> {:tldr "Short summary." :full-content "## Intro\n\nFull content here."}

  (extract-tldr "## Introduction\n\nNo TLDR here.")
  ;=> {:tldr "" :full-content "## Introduction\n\nNo TLDR here."}
  )

(defn reading-minutes
  "Estimated reading time in whole minutes, at least 1."
  [markdown-content]
  (-> (count (re-seq #"\S+" markdown-content))
      (/ words-per-minute)
      Math/ceil
      long
      (max 1)))

^:rct/test
(comment
  (reading-minutes (str/join " " (repeat 401 "word"))) ;=> 3
  (reading-minutes "") ;=> 1
  )

(defn parse-frontmatter
  "Split YAML frontmatter from markdown body."
  [raw-text]
  (if-let [[_ yaml-str body] (re-matches #"(?s)---\n(.*?)\n---\n(.*)" raw-text)]
    {:metadata (yaml/parse-string yaml-str)
     :body     (str/trim body)}
    {:metadata {}
     :body     (str/trim raw-text)}))

^:rct/test
(comment
  (:metadata (parse-frontmatter "---\ntags:\n  - clojure\n---\n# Hello"))
  ;=>> {:tags ["clojure"]}

  (:body (parse-frontmatter "---\ntags:\n  - clojure\n---\n# Hello"))
  ;=> "# Hello"

  (parse-frontmatter "No frontmatter here.")
  ;=> {:metadata {} :body "No frontmatter here."}
  )

(defn inst->date-string
  "Convert an inst to YYYY-MM-DD string."
  [inst-obj]
  (.format (java.text.SimpleDateFormat. "yyyy-MM-dd") inst-obj))

(defn ->vector
  "Ensure value is a vector."
  [coll]
  (if (vector? coll) coll (vec coll)))

(defn normalize-metadata
  "Normalize YAML metadata to proper types."
  [metadata]
  (reduce-kv
   (fn [acc k v]
     (let [nk (keyword (name k))]
       (case nk
         :date      (assoc acc nk (if (inst? v) (inst->date-string v) (str v)))
         (:tags :rss-feeds :aliases) (assoc acc nk (->vector v))
         :repos     (assoc acc nk (mapv ->vector v))
         (assoc acc nk v))))
   {}
   metadata))

^:rct/test
(comment
  (:tags (normalize-metadata {:tags ["clojure" "web"]}))
  ;=> ["clojure" "web"]

  (:date (normalize-metadata {:date "2026-02-20"}))
  ;=> "2026-02-20"

  (:date (normalize-metadata {:date #inst "2026-02-20T00:00:00.000Z"}))
  ;=> "2026-02-20"

  (:tags (normalize-metadata {:tags '("a" "b")}))
  ;=> ["a" "b"]
  )

(defn validate
  "Return item when it matches schema. Throw with humanized errors otherwise."
  [schema file-path item]
  (when-let [explanation (m/explain schema item)]
    (throw (ex-info (str "Invalid content file: " file-path "\n"
                         (pr-str (me/humanize explanation)))
                    {:file   file-path
                     :errors (me/humanize explanation)})))
  item)

^:rct/test
(comment
  (validate page-schema "TLDR.md" {:slug "tldr" :title "TLDR" :md-content ""})
  ;=>> {:slug "tldr"}

  (try (validate page-schema "TLDR.md"
                 {:slug "tldr" :title "TLDR" :md-content "" :generated-by "Claude"})
       (catch clojure.lang.ExceptionInfo e (:errors (ex-data e))))
  ;=> ["a page with generated-by needs a date"]
  )

(defn load-post
  "Load a markdown file into a post map.
   Derives slug and title from filename. Stores raw markdown (no HTML).
   Validates against schema and throws with clear errors on failure."
  [file-path]
  (let [raw                          (slurp file-path)
        {:keys [metadata body]}      (parse-frontmatter raw)
        {:keys [tldr full-content]}  (extract-tldr body)
        post (-> metadata
                 normalize-metadata
                 (assoc :slug             (filepath->slug file-path)
                        :title            (filepath->title file-path)
                        :md-content       full-content
                        :md-content-short tldr
                        :reading-minutes  (reading-minutes full-content)))]
    (validate post-schema file-path post)))

(defn list-md-files
  "List all .md files in dir, or nil when dir does not exist."
  [dir]
  (let [dir (io/file dir)]
    (when (.isDirectory dir)
      (->> (.listFiles dir)
           (filter #(str/ends-with? (.getName %) ".md"))
           (map str)
           sort))))

(defn load-md-file
  "Load a markdown file into its normalized frontmatter plus :md-content."
  [file-path]
  (let [{:keys [metadata body]} (parse-frontmatter (slurp file-path))]
    (assoc (normalize-metadata metadata) :md-content body)))

(defn load-project
  "Load a project file. The filename is the project name, its slug the project tag."
  [file-path]
  (validate project-schema file-path
            (assoc (load-md-file file-path)
                   :tag  (filepath->slug file-path)
                   :name (filepath->title file-path))))

(defn load-page
  "Load a page file. The filename is the page title, its slug the page route."
  [file-path]
  (validate page-schema file-path
            (assoc (load-md-file file-path)
                   :slug  (filepath->slug file-path)
                   :title (filepath->title file-path))))

(defn sort-by-latest-post
  "Sort projects by the date of their latest listed article, newest first.
   Projects without listed articles come last."
  [projects posts]
  (let [latest (fn [{:keys [tag]}]
                 (->> posts
                      (remove :unlisted)
                      (keep #(when (some #{tag} (:tags %)) (:date %)))
                      sort
                      last))]
    (vec (sort-by latest #(compare %2 %1) projects))))

^:rct/test
(comment
  (sort-by-latest-post [{:tag "old"} {:tag "none"} {:tag "new"}]
                       [{:date "2020-01-01" :tags ["old"]}
                        {:date "2026-01-01" :tags ["new"]}
                        {:date "2021-01-01" :tags ["old"]}
                        {:date "2027-01-01" :tags ["old"] :unlisted true}])
  ;=> [{:tag "new"} {:tag "old"} {:tag "none"}]
  )

(defn load-content
  "All site content: posts, projects and pages."
  []
  (let [posts (mapv load-post (list-md-files blog-dir))]
    {:posts    posts
     :projects (sort-by-latest-post (map load-project (list-md-files projects-dir)) posts)
     :pages    (mapv load-page (list-md-files pages-dir))}))

(defmacro content-data
  "Embed all site content in the CLJS bundle at compile time.
   Reads the filesystem at every macro expansion so new content
   appears after a `db.cljc` recompile without restarting the JVM."
  []
  (load-content))
