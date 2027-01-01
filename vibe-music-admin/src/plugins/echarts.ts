import { onBeforeUnmount, shallowRef, watch, type Ref } from "vue";
import * as echarts from "echarts/core";
import { PieChart, BarChart, LineChart } from "echarts/charts";
import { CanvasRenderer, SVGRenderer } from "echarts/renderers";
import {
  GridComponent,
  TitleComponent,
  LegendComponent,
  TooltipComponent
} from "echarts/components";

echarts.use([
  PieChart,
  BarChart,
  LineChart,
  CanvasRenderer,
  SVGRenderer,
  GridComponent,
  TitleComponent,
  LegendComponent,
  TooltipComponent
]);

/** 图表页面按需加载引擎；实例、尺寸监听与当前组件共同销毁。 */
export function useECharts(
  target: Ref<HTMLElement | undefined>,
  config: { theme: Ref<string>; renderer?: "canvas" | "svg" }
) {
  const options = shallowRef<echarts.EChartsCoreOption>();
  let chart: echarts.EChartsType | undefined;
  let observer: ResizeObserver | undefined;
  let element: HTMLElement | undefined;
  let theme: string | undefined;
  let disposed = false;

  function release() {
    observer?.disconnect();
    observer = undefined;
    chart?.dispose();
    chart = undefined;
    element = undefined;
  }

  watch(
    [target, config.theme, options],
    ([nextElement, nextTheme, nextOptions]) => {
      if (disposed) return;
      if (!nextElement || !nextOptions) {
        release();
        return;
      }
      if (element !== nextElement || theme !== nextTheme) {
        release();
        element = nextElement;
        theme = nextTheme;
        chart = echarts.init(element, theme, { renderer: config.renderer });
        observer = new ResizeObserver(() => {
          if (element?.clientWidth && element?.clientHeight) chart?.resize();
        });
        observer.observe(element);
      }
      chart?.setOption({ backgroundColor: "transparent", ...nextOptions }, true);
    },
    { flush: "post" }
  );

  onBeforeUnmount(() => {
    disposed = true;
    release();
    options.value = undefined;
  });

  return {
    setOptions(value: echarts.EChartsCoreOption) {
      if (!disposed) options.value = value;
    }
  };
}
