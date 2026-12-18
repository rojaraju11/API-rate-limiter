-- Use thousandths of a token so partial refills survive rejected requests.
redis.replicate_commands()
local key = KEYS[1]
local capacity = tonumber(ARGV[1]) * 1000
local rate = tonumber(ARGV[2])
local clock = redis.call('TIME')
local now = clock[1] * 1000 + math.floor(clock[2] / 1000)
local state = redis.call('HMGET', key, 'balance', 'updated')
local balance = tonumber(state[1]) or capacity
local updated = tonumber(state[2]) or now
now = math.max(now, updated)
balance = math.min(capacity, balance + (now - updated) * rate)

local allowed, retry = 0, 0
if balance >= 1000 then
    balance = balance - 1000
    allowed = 1
else
    retry = math.ceil((1000 - balance) / (rate * 1000))
end

redis.call('HSET', key, 'balance', balance, 'updated', now)
-- Once even an empty bucket would be full, a fresh key is equivalent.
redis.call('PEXPIRE', key, math.ceil(capacity / rate))
return {allowed, math.floor(balance / 1000), retry}
