(ns top.kzre.krro.plugin.painting.editor.core.mode.painting
  "单张画布的绘制, 插画，漫画走这个流程。绘制数据直接进入 CanvasData."
  (:require
   [taoensso.timbre :as log]
   [top.kzre.krro.core.core :as kcc]
   [top.kzre.krro.core.frame :as frame]
   [top.kzre.krro.plugin.painting.core.spec :as spec]
   [top.kzre.krro.plugin.painting.core.store :as store]
   [top.kzre.krro.plugin.painting.editor.core.ui.layer-browser :as lb]
   [top.kzre.krro.plugin.painting.editor.core.ui.tool-bar :as tb]
   [top.kzre.krro.ui.core.core :as krro.ui]
   [top.kzre.krro.ui.core.spec.popup :as popup])
  (:import
    (top.kzre.krro.ui.core.spec IElement)
    [top.kzre.krro.util.math KMath]))

(def ^:private divider-width 5)
(def ^:private left-percent-init 70)

;; TODO 场外通信
(def ^:private toggle-tool-bar-key ::toggle-tool-bar)

(defn ensure-canvas [state-atom canvas-id]
  (let [[old _] (swap-vals! state-atom assoc :canvas-id canvas-id)]
    (if-let [old-canvas-id (:canvas-id old)]
      (when-not (= old-canvas-id canvas-id)
        ;; 切换资源
        (store/unreg-canvas-store canvas-id)
        (when canvas-id
          (store/reg-canvas-store canvas-id)))
      ;; 创建资源
      (when canvas-id
        (store/reg-canvas-store canvas-id)))))

;; TODO FIX menu 使用注册的方式编写，因为各个插件共用一个menu
(defn- canvas-container-key [] ::canvas-container)

(defn- left-basis-init [^IElement el]
  (when el
    (* left-percent-init 0.01 (.getWidth el))))

;(menu-bar/menu-bar frame)
(defn- component [_]
  (log/info "create component instance")
  (let [state-atom  (atom {})
        split-atom 
        (atom 
          {:dragging false
           :start-x nil
           :start-left-basis nil
           :left-basis nil})
        canvas-container-atom (atom nil)
        clamp-left-basis
        (fn [left-basis]
          (if-let [canvas-container @canvas-container-atom]
            (KMath/clampD left-basis
                          0
                          (- (.getWidth canvas-container)
                             divider-width))
            left-basis))
        get-left-basis
        (fn []
          (let [recorded-basis (:left-basis @split-atom)]
            (when-let [left-basis
                       (or recorded-basis
                           (left-basis-init @canvas-container-atom))]
              (let [clamped (clamp-left-basis left-basis)]
                (when-not recorded-basis
                  (swap! split-atom assoc
                         :left-basis clamped))
                clamped))))
        divider-width-css-value
        (str divider-width "px")
        divider-on-press
        (fn [{:keys [screen-x]}]
          (let [left-basis (get-left-basis)]
            (when left-basis
              (swap! split-atom assoc
                     :dragging true
                     :start-x screen-x
                     :left-basis left-basis
                     :start-left-basis left-basis))))
        divider-on-release
        (fn [_]
          (swap! split-atom assoc
                 :dragging false))
        component-on-unmount
        (fn [_]
          ;; 画布资源，由SPA 组件管理
          (ensure-canvas state-atom nil))
        component-on-mount
        (fn [_ frame]
          (let [canvas-container-ref (krro.ui/ref frame (canvas-container-key))]
            (log/debug "find canvas container ref=" canvas-container-ref)
            (reset! canvas-container-atom canvas-container-ref)))]
    {:on-unmount component-on-unmount
     :on-mount component-on-mount
     :render
     (fn [_ frame]
       ;; 每个Frame 只可能出现单个 Canvas
       (let [canvas-id (frame/param frame spec/canvas-id-key)]
         (ensure-canvas state-atom canvas-id)
         (if canvas-id
           [:dom {:ref ::dom
                  :stylesheet
                  ["classpath:/resources/krro/plugin/painting/editor/core/stylesheets/layer_browser.dark.edn"]
                  }
            [:div {:style
                   {:display "flex"
                    :flex-direction "column"
                    :width "100%"
                    :height "100%"}}
             ;; 顶部工具选择栏
             (tb/tool-bar-vnode
               {:style {:width "auto"}}
               canvas-id frame)
             [:div {:ref (canvas-container-key)
                    :style
                    {:flex-grow 1

                     :display "flex"
                     :flex-direction "row"}
                    }
              ;; 左侧画布
              [:krro.painting/canvas
               {:krro.painting/canvas-id canvas-id
                :style
                (let [styles {:flex-shrink 0}]
                  (if-let [left-basis (get-left-basis)]
                    (assoc styles
                      :flex-basis (str left-basis "px")
                      :width "auto")
                    (assoc styles :width (str left-percent-init "%"))))}]
              ;; 中间的divider
              [:div
               {:style
                {:width divider-width-css-value
                 :flex-shrink 0
                 :cursor "h_resize"}
                :on-drag
                (fn [{:keys [screen-x]}]
                  (let [{:keys [dragging start-x start-left-basis]} @split-atom]
                    (when (and dragging start-x start-left-basis)
                      (let [delta (- screen-x start-x)
                            new-basis (clamp-left-basis (double (+ start-left-basis delta)))]
                        (swap! split-atom assoc
                               :left-basis new-basis)
                        (kcc/rerender! frame)
                        (log/info "on drag, new-basis=" new-basis))
                      )))
                :on-press divider-on-press
                :on-release divider-on-release}]
              ;; 右侧图层面板
              (lb/layer-browser
                ;; 涉及到控制逻辑的样式留在这里
                {:style
                 {:flex-grow 1
                  :flex-shrink 1
                  :min-width "0px"}}
                canvas-id frame)]]]
           [:text :content "Invalid Canvas State."])
         ))}))


(defn mount
  []
  (krro.ui/reg-component ::component component)
  (kcc/define-major-mode
    :krro.painting/painting
    :layout [::component]
    :keymap
    {:l     :krro.painting/log-layers
     :s     :krro.painting.anchor/enter-adjust-width-modal
     :e     :krro.painting.anchor/enter-extrude-anchor-modal
     :x     :krro.painting/delete-selected-anchors
     [:C-g] :krro.painting/group-selected-layers})
  )