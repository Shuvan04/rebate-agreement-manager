// Each rate on its own part: A level's rate applies only to the sales inside that level.
//
// sales   what the customer bought, for example 1200000
// levels  lowest first, for example [[from: 500000, percent: 2], [from: 1000000, percent: 3]]
// A level ends where the next one starts, and the last one has no end. The last value is the rebate.

def rebate = 0

levels.eachWithIndex { level, i ->
    def next = levels[i + 1]
    def end = next && next.from < sales ? next.from : sales
    def salesInLevel = end - level.from
    if (salesInLevel > 0) rebate += salesInLevel * level.percent / 100
}

rebate
