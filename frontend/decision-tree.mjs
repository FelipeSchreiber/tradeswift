export function decisionTree({tree, accuracy} = {}) {
  if (!Array.isArray(tree?.left_children)) return null
  const {left_children: left, right_children: right, split_conditions: cuts, split_indices: indices, default_left: defaults} = tree
  const x = [], y = [], text = [], branches = [], colors = []
  const seen = new Set()
  let leaves = 0
  function visit(node, depth) {
    if (!Number.isInteger(node) || node < 0 || node >= left.length || seen.has(node) || depth > 64) {
      throw new Error('Invalid decision tree')
    }
    seen.add(node)
    y[node] = -depth
    const leaf = left[node] === -1
    colors[node] = leaf ? '#007d67' : '#1a4774'
    const value = cuts[node].toPrecision(5)
    if (leaf) {
      x[node] = leaves++
      text[node] = 'leaf ' + value
      return
    }
    visit(left[node], depth + 1)
    visit(right[node], depth + 1)
    x[node] = (x[left[node]] + x[right[node]]) / 2
    text[node] = 'f' + indices[node] + ' < ' + value
    for (const child of [left[node], right[node]]) {
      const yes = child === left[node]
      const missing = Boolean(defaults[node]) === yes
      branches.push({type:'scatter', mode:'lines+text', x:[x[node], (x[node] + x[child]) / 2, x[child]],
        y:[-depth, -depth - .5, -depth - 1], text:['', (yes ? 'yes' : 'no') + (missing ? ', missing' : ''), ''],
        hoverinfo:'skip', line:{color:yes ? '#007d67' : '#ba5835', width:1.5}})
    }
  }
  visit(0, 0)
  const nodes = {type:'scatter', mode:'markers+text', x, y, text, textposition:'top center',
    marker:{color:colors, size:10}, hovertemplate:'%{text}<extra></extra>'}
  return {data:[...branches, nodes], layout:{title:{text:'Tree 2 · holdout accuracy ' + (100 * accuracy).toFixed(2) + '%'},
    showlegend:false, xaxis:{visible:false}, yaxis:{visible:false}, margin:{t:48, b:36, l:60, r:60}}}
}
