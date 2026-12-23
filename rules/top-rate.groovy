// Top rate on everything: The highest level reached sets one rate for all sales.
//
// sales   what the customer bought, for example 1200000
// levels  lowest first, for example [[from: 500000, percent: 2], [from: 1000000, percent: 3]]
// Sales must go above a level to reach it. The last value is the rebate.

def reached = levels.findAll { sales > it.from }

reached ? sales * reached.last().percent / 100 : 0
