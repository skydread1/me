(ns loicb.me.build.redirects
  "Netlify _redirects file for deployment: a 301 from each post alias to its
   post. An alias is the title of an article the post replaces, in the
   Obsidian `aliases` frontmatter."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [loicb.me.build.md :as md]
            [loicb.me.util :as util]))

(defn- redirects
  "Map from each alias route to its post route. Throw when an alias slug is a
   post slug or another alias slug: Netlify would then ignore the redirect or
   pick one of the two."
  [posts]
  (let [pairs  (for [{:keys [slug aliases]} posts
                     alias aliases]
                 [(util/slugify alias) slug])
        counts (frequencies (concat (map :slug posts) (map first pairs)))]
    (when-let [taken (seq (distinct (filter #(< 1 (counts %)) (map first pairs))))]
      (throw (ex-info (str "Aliases already in use: " (str/join ", " taken))
                      {:aliases (vec taken)})))
    (into {} (for [[from to] pairs]
               [(str "/blog/" from) (str "/blog/" to)]))))

^:rct/test
(comment
  (redirects [{:slug "new" :aliases ["Old One" "Older"]} {:slug "other"}])
  ;=> {"/blog/old-one" "/blog/new" "/blog/older" "/blog/new"}

  (try (redirects [{:slug "new" :aliases ["Other"]}
                   {:slug "other"}
                   {:slug "third" :aliases ["Old"]}
                   {:slug "fourth" :aliases ["old"]}])
       (catch clojure.lang.ExceptionInfo e (ex-data e)))
  ;=> {:aliases ["other" "old"]}
  )

(defn write-redirects!
  "Write the _redirects file into out-dir."
  [out-dir]
  (let [routes (redirects (:posts (md/load-content)))]
    (spit (io/file out-dir "_redirects")
          (str/join (for [[from to] routes] (str from " " to " 301\n"))))
    (println (str "Generated: " (count routes) " redirects in " out-dir "/_redirects"))))
