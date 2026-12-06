(ns loicb.me.build.html
  "Static HTML pages for deployment: the home page, then one page per vault
   page and per post. Every page is the same SPA shell with its own title, description
   and Open Graph tags, so link previews show the right page."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [loicb.me.build.md :as md]
            [loicb.me.config :as config]
            [loicb.me.util :as util]))

(def template-file "resources/index-template.html")

(def manifest-file "resources/public/js/manifest.edn")

(defn- escape-attr
  [s]
  (str/escape s {\& "&amp;" \< "&lt;" \> "&gt;" \" "&quot;"}))

(defn- plain-text
  "Markdown summary as one line of plain text."
  [markdown]
  (-> markdown util/strip-inline-md (str/replace #"\s+" " ")))

^:rct/test
(comment
  (plain-text "See [MAGIC](https://x.y) and `cljr`,\nnow **stable**.")
  ;=> "See MAGIC and cljr, now stable."
  )

(defn- route->file
  "Output file of a route, relative to the output directory."
  [route]
  (str/replace (str route "/index.html") #"^/+" ""))

^:rct/test
(comment
  (route->file "/") ;=> "index.html"
  (route->file "/blog/my-post") ;=> "blog/my-post/index.html"
  )

(defn site-pages
  "One page spec per route: home, every page, then every post."
  [bio {:keys [posts pages]}]
  (vec (concat [{:route "/" :description bio}]
               (for [{:keys [slug title description]} pages]
                 {:route (str "/" slug) :page-name title :description (or description bio)})
               (for [{:keys [slug title md-content-short]} posts]
                 {:route       (str "/blog/" slug)
                  :page-name   title
                  :description (plain-text md-content-short)
                  :og-type     "article"}))))

^:rct/test
(comment
  (site-pages "An intro."
              {:pages [{:slug "tldr" :title "TLDR"}
                       {:slug "oss" :title "Open Source" :description "Repos."}]
               :posts [{:slug "p" :title "Post" :md-content-short "A `tldr`."}]})
  ;=>
  [{:route "/" :description "An intro."}
   {:route "/tldr" :page-name "TLDR" :description "An intro."}
   {:route "/oss" :page-name "Open Source" :description "Repos."}
   {:route       "/blog/p"
    :page-name   "Post"
    :description "A tldr."
    :og-type     "article"}])

(defn render-page
  "Fill the HTML template for one page."
  [template {:keys [author]} js-path {:keys [route page-name description og-type]}]
  (reduce-kv (fn [html k v]
               (str/replace html (str "{{" (name k) "}}") (escape-attr v)))
             template
             {:title       (util/page-title author page-name)
              :og-title    (or page-name author)
              :og-type     (or og-type "website")
              :site-name   author
              :description description
              :url         (str (:base-url config/config) (when (not= route "/") route))
              :image       (str (:base-url config/config) "/logo.png")
              :main-js     js-path
              :style-css   "/css/style.css"}))

^:rct/test
(comment
  (render-page "<title>{{title}}</title><meta content=\"{{description}}\"><link href=\"{{url}}\">"
               {:author "Loic"}
               "/js/main.js"
               {:route "/blog/p" :page-name "A & B" :description "Say \"hi\"."})
  ;=> "<title>A &amp; B | Loic</title><meta content=\"Say &quot;hi&quot;.\"><link href=\"https://www.loicb.dev/blog/p\">"
  )

(defn- main-js-path
  []
  (->> (edn/read-string (slurp manifest-file))
       (some #(when (= :main (:module-id %)) (:output-name %)))
       (str "/js/")))

(defn write-pages!
  "Write every page into out-dir."
  [out-dir]
  (let [site     (:site config/config)
        pages    (site-pages (:bio site) (md/load-content))
        template (slurp template-file)
        js-path  (main-js-path)]
    (doseq [page pages
            :let [file (io/file out-dir (route->file (:route page)))]]
      (io/make-parents file)
      (spit file (render-page template site js-path page)))
    (println (str "Generated: " (count pages) " pages in " out-dir "/"))))
