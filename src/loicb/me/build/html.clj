(ns loicb.me.build.html
  "Static HTML pages for deployment: the home page, then one page per vault
   page and per post, with a sitemap.xml that lists them and a robots.txt that
   points to it. Every page is the same SPA shell with its own title, description
   and Open Graph tags, so link previews show the right page. Its content is
   in the HTML too, for readers and crawlers that do not run JavaScript. The
   SPA replaces it on its first render."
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

(defn- route-url
  "Absolute URL of a route. The home page has no trailing slash."
  [route]
  (str (:base-url config/config) (when (not= route "/") route)))

^:rct/test
(comment
  (route-url "/") ;=> "https://www.loicb.dev"
  (route-url "/blog/p") ;=> "https://www.loicb.dev/blog/p"
  )

(defn- article-html
  "Title and rendered markdown of a post or page."
  [title md-content]
  (str "<article class=\"post-detail\"><h1>" (escape-attr title) "</h1>"
       "<div class=\"markdown-content\">" (md/md->html md-content) "</div></article>"))

^:rct/test
(comment
  (article-html "A & B" "## Intro\n\nText.")
  ;=> "<article class=\"post-detail\"><h1>A &amp; B</h1><div class=\"markdown-content\"><h2>Intro</h2>\n<p>Text.</p>\n</div></article>"
  )

(defn- home-html
  "The bio, then a link to every listed post, newest first."
  [bio posts]
  (str "<p class=\"bio\">" (escape-attr bio) "</p><ul class=\"post-list\">"
       (str/join (for [{:keys [slug title date]} (->> posts
                                                      (remove :unlisted)
                                                      (sort-by :date #(compare %2 %1)))]
                   (str "<li class=\"post-item\"><a href=\"/blog/" slug "\">" (escape-attr title) "</a> "
                        "<span class=\"post-date\">" date "</span></li>")))
       "</ul>"))

^:rct/test
(comment
  (home-html "Hi." [{:slug "old" :title "Old" :date "2025-01-01"}
                    {:slug "new" :title "New" :date "2026-01-01"}
                    {:slug "draft" :title "Draft" :date "2027-01-01" :unlisted true}])
  ;=> "<p class=\"bio\">Hi.</p><ul class=\"post-list\"><li class=\"post-item\"><a href=\"/blog/new\">New</a> <span class=\"post-date\">2026-01-01</span></li><li class=\"post-item\"><a href=\"/blog/old\">Old</a> <span class=\"post-date\">2025-01-01</span></li></ul>"
  )

(defn site-pages
  "One page spec per route: home, every page, then every post. :content is
   the HTML of the page. The spec of an unlisted post carries :unlisted true."
  [bio {:keys [posts pages]}]
  (vec (concat [{:route "/" :description bio :content (home-html bio posts)}]
               (for [{:keys [slug title description md-content]} pages]
                 {:route       (str "/" slug)
                  :page-name   title
                  :description (or description bio)
                  :content     (article-html title md-content)})
               (for [{:keys [slug title md-content-short md-content unlisted]} posts]
                 (cond-> {:route       (str "/blog/" slug)
                          :page-name   title
                          :description (plain-text md-content-short)
                          :og-type     "article"
                          :content     (article-html title md-content)}
                   unlisted (assoc :unlisted true))))))

^:rct/test
(comment
  (->> (site-pages "An intro."
                   {:pages [{:slug "tldr" :title "TLDR" :md-content "Text."}
                            {:slug "oss" :title "Open Source" :description "Repos." :md-content "Text."}]
                    :posts [{:slug "p" :title "Post" :md-content-short "A `tldr`." :md-content "Text."}
                            {:slug "d" :title "Draft" :md-content-short "Soon." :md-content "Soon." :unlisted true}]})
       (map #(dissoc % :content)))
  ;=>
  [{:route "/" :description "An intro."}
   {:route "/tldr" :page-name "TLDR" :description "An intro."}
   {:route "/oss" :page-name "Open Source" :description "Repos."}
   {:route       "/blog/p"
    :page-name   "Post"
    :description "A tldr."
    :og-type     "article"}
   {:route       "/blog/d"
    :page-name   "Draft"
    :description "Soon."
    :og-type     "article"
    :unlisted    true}])

(defn render-page
  "Fill the HTML template for one page. The content is HTML, so it is the
   only value not escaped."
  [template {:keys [author]} js-path {:keys [route page-name description og-type content]}]
  (-> (reduce-kv (fn [html k v]
                   (str/replace html (str "{{" (name k) "}}") (escape-attr v)))
                 template
                 {:title       (util/page-title author page-name)
                  :og-title    (or page-name author)
                  :og-type     (or og-type "website")
                  :site-name   author
                  :description description
                  :url         (route-url route)
                  :image       (str (:base-url config/config) "/logo.png")
                  :main-js     js-path
                  :style-css   "/css/style.css"})
      (str/replace "{{content}}" content)))

^:rct/test
(comment
  (render-page "<title>{{title}}</title><meta content=\"{{description}}\"><link href=\"{{url}}\"><main>{{content}}</main>"
               {:author "Loic"}
               "/js/main.js"
               {:route "/blog/p" :page-name "A & B" :description "Say \"hi\"." :content "<p>A &amp; B</p>"})
  ;=> "<title>A &amp; B | Loic</title><meta content=\"Say &quot;hi&quot;.\"><link href=\"https://www.loicb.dev/blog/p\"><main><p>A &amp; B</p></main>"
  )

(defn- sitemap-xml
  "Sitemap of the given routes."
  [routes]
  (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
       "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n"
       (str/join (for [route routes]
                   (str "  <url><loc>" (route-url route) "</loc></url>\n")))
       "</urlset>\n"))

^:rct/test
(comment
  (sitemap-xml ["/" "/blog/p"])
  ;=> "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n  <url><loc>https://www.loicb.dev</loc></url>\n  <url><loc>https://www.loicb.dev/blog/p</loc></url>\n</urlset>\n"
  )

(defn- main-js-path
  []
  (->> (edn/read-string (slurp manifest-file))
       (some #(when (= :main (:module-id %)) (:output-name %)))
       (str "/js/")))

(defn write-pages!
  "Write every page, sitemap.xml of the listed pages, and robots.txt into
   out-dir."
  [out-dir]
  (let [site     (:site config/config)
        pages    (site-pages (:bio site) (md/load-content))
        template (slurp template-file)
        js-path  (main-js-path)]
    (doseq [page pages
            :let [file (io/file out-dir (route->file (:route page)))]]
      (io/make-parents file)
      (spit file (render-page template site js-path page)))
    (spit (io/file out-dir "sitemap.xml") (sitemap-xml (map :route (remove :unlisted pages))))
    (spit (io/file out-dir "robots.txt")
          (str "User-agent: *\nAllow: /\n\nSitemap: " (route-url "/sitemap.xml") "\n"))
    (println (str "Generated: " (count pages) " pages, sitemap.xml and robots.txt in " out-dir "/"))))
