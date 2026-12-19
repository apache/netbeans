<?php

/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

function returnMethodChainRef1($factory): Exception {
$exception = Exception::create()
        ->message('a')
    ->code(1);
    return $exception;
}

function returnMethodChainRef2($factory): Exception {
    $exception = $factory->create()
 ->message('a')
            ->code(1);
    return $exception;
}

function returnMethodChain1($factory): Exception {
          return Exception::create()
 ->message('a')
        ->code(1);
}

function returnMethodChain2($factory): Exception {
          return Exception::create()->message('a')
        ->code(1);
}

function returnMethodChain3($factory): Exception {
     return $factory->create()
    ->message('a')
             ->code(1);
}

function returnMethodChain4($factory): Exception {
     return $factory
         ->create()
    ->message('a')
             ->code(1);
}

