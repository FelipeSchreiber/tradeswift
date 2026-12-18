// The model-selection command writes one asset with either a holdout or a parameter grid.
export function selectionChart(report) {
  const keys = Object.keys(report ?? {})
  if (keys.length !== 1 || !['di', 'ibov', 'usdbrl'].includes(keys[0])) return null
  const result = report[keys[0]]
  if (Array.isArray(result?.truth) && Array.isArray(result.holdout)) {
    const {truth: x, holdout: y, mse} = result
    if (!x.length || x.length !== y.length) throw new Error('Invalid forecast holdout')
    // With binary x, least squares fits each class mean exactly.
    const means = [0, 1].map(label => {
      const values = y.filter((_, i) => x[i] === label)
      return values.reduce((a, b) => a + b, 0) / values.length
    })
    return {
      data: [
        {type: 'scatter', x, y, mode: 'markers', name: 'Predictions', marker: {color: 'blue'}},
        {type: 'scatter', x, y: x, mode: 'lines', name: 'Perfect Fit', line: {color: 'gray', dash: 'dash'}},
        {type: 'scatter', x, y: x.map(v => means[v]), mode: 'lines', name: 'Regression Line', line: {color: 'red'}}
      ],
      layout: {title: {text: 'Model Performance (MSE = ' + mse.toFixed(2) + ')'},
               xaxis: {title: {text: 'True Values'}}, yaxis: {title: {text: 'Predicted Values'}}}
    }
  }
  if (!Array.isArray(result?.params) || !Array.isArray(result.scores)) return null
  const {params, scores} = result
  if (!params.length || params.length !== scores.length) throw new Error('Invalid forecast grid')
  const layout = {height: 1600, showlegend: false, grid: {rows: 4, columns: 1, pattern: 'independent'}}
  const data = ['learning_rate', 'max_depth', 'n_estimators', 'colsample_bytree'].map((name, i) => {
    const groups = new Map()
    params.forEach((row, index) => {
      const group = groups.get(row[name]) ?? {sum: 0, count: 0}
      group.sum -= scores[index]
      group.count++
      groups.set(row[name], group)
    })
    const suffix = i === 0 ? '' : String(i + 1)
    layout['xaxis' + suffix] = {title: {text: name}, type: 'category'}
    layout['yaxis' + suffix] = {title: {text: 'Mean Squared Error'}}
    return {type: 'bar', name, x: Array.from(groups.keys(), String),
      y: Array.from(groups.values(), g => g.sum / g.count), xaxis: 'x' + suffix, yaxis: 'y' + suffix}
  })
  return {data, layout}
}
